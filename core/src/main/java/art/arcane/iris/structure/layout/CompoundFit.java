/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.CompoundYard.Stand;
import art.arcane.iris.structure.layout.CompoundYard.Taste;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** One try at fitting everything a compound has into walls of a given size. Nothing is drawn yet. */
final class CompoundFit {
    private static final long GATE_SALT = 617L;
    private static final long TASTE_SALT = 619L;
    /** Free blocks kept between the inner ward and the buildings outside of it. */
    private static final int LANE = 4;
    private static final int GATE_ROOM = 7;
    private static final int GATE_WAY = 7;
    private static final int COURT_EDGE = 4;
    private static final int LEAST_COURT = 5;
    private static final int CLOISTER_ENTRY = 9;
    private static final double TURNED_WARD = 0.35D;
    /** How much the ground may rise under a building, which is dug level for it. */
    private static final int MAX_RISE = 12;
    /** What standing flush with something on one side is worth. */
    private static final double FLUSH = 2;
    /** More than the sums of a few costs can be off by. */
    private static final double ROUNDING = 1e-6;

    private final IrisCompoundLayout settings;
    private final LayoutContext context;
    private final CompoundContents contents;
    private final CompoundGrounds grounds;
    private final LayoutDraft draft;
    private final LayoutNoise taste;
    private final List<Enclosure> enclosures = new ArrayList<>();
    private final List<Stand> stands = new ArrayList<>();
    private List<WallCorner> outline;
    private Stand main;
    private CompoundYard yard;
    private WallCorner court;
    private int courtReach;
    private Cloister cloister;
    private int missing;

    /** A wall that closes off a ward, and the gate into it. */
    record Enclosure(WallPlanner wall, WallGate gate, IrisLayoutWall settings) {
    }

    /** @param garden how far the garden reaches from its middle */
    record Cloister(int x, int z, int garden, int walk) {
        /** With the low wall around the garden and the walk. */
        LayoutBounds bounds() {
            return new LayoutBounds(x, z, x, z).grown(garden + 1 + walk);
        }
    }

    CompoundFit(IrisCompoundLayout settings, LayoutContext context, CompoundContents contents, CompoundGrounds grounds, LayoutDraft draft) {
        this.settings = settings;
        this.context = context;
        this.contents = contents;
        this.grounds = grounds;
        this.draft = draft;
        this.taste = new LayoutNoise(context.seed() + TASTE_SALT);
    }

    /**
     * Whether everything that has to stand does, inside walls around about {@code area} columns.
     *
     * @param most how many buildings may be missing before it is no use to go on
     */
    boolean arrange(double area, double wardArea, int most) {
        List<WallCorner> loop = grounds.settle(area);
        outline = loop;
        RNG rng = new RNG(context.seed() + GATE_SALT);
        if (loop == null || !enclose(loop, settings.getWall(), null, rng)) {
            return false;
        }
        IrisCompoundWard ward = settings.getWard();
        if (ward != null && !encloseWard(loop, ward.getWall(), Math.sqrt(wardArea / area), rng)) {
            return false;
        }
        boolean gathered = settings.getCloister() != null;
        if (gathered && !openCloister()) {
            return false;
        }
        int home = ward == null ? CompoundYard.OUTER : CompoundYard.INNER;
        if (contents.main() != null) {
            main = gathered && ward == null ? yard.find(contents.main(), home, 0, this::besideCloister) : null;
            main = main == null ? yard.find(contents.main(), home, 0, stand -> mainCost(stand, home)) : main;
            if (main == null) {
                return false;
            }
            stand(main, true);
        }
        if (!gathered && !openCourt()) {
            return false;
        }
        return hasWardRoom() && fill(contents.buildings(), contents.leastBuildings(), CompoundYard.OUTER, gathered, most)
                && fill(contents.wardBuildings(), contents.leastWardBuildings(), CompoundYard.INNER, false, most);
    }

    List<WallCorner> outline() {
        return outline;
    }

    private boolean enclose(List<WallCorner> loop, IrisLayoutWall wallSettings, BlockFace favoured, RNG rng) {
        int room = GateDrawing.reach(wallSettings) + wallSettings.getTowers().widestRadius() + GATE_ROOM;
        WallGate gate = grounds.gate(loop, room, favoured, rng);
        if (gate == null) {
            return false;
        }
        WallPlanner wall = new WallPlanner(context, draft, wallSettings, loop, List.of(gate), (x, z) -> false);
        wall.settle();
        if (wall.gates().isEmpty()) {
            return false;
        }
        enclosures.add(new Enclosure(wall, gate, wallSettings));
        if (yard == null) {
            yard = new CompoundYard(CompoundGrounds.bounds(loop).grown(1), context.terrain());
            yard.enclose(wall, CompoundYard.OUTER, context.terrain(), LANE);
            yard.openGate(wall, gate, wallSettings, GATE_WAY);
            yard.enterAt(wall.inside(gate));
        } else {
            yard.enclose(wall, CompoundYard.INNER, context.terrain(), LANE);
            yard.openGate(wall, gate, wallSettings, LANE);
            WallCorner inside = wall.inside(gate);
            yard.visit(inside.x(), inside.z());
        }
        return true;
    }

    /** Draws the inner wall as a smaller copy of the outer one, moved to the ground the main building is meant for. */
    private boolean encloseWard(List<WallCorner> loop, IrisLayoutWall wallSettings, double scale, RNG rng) {
        double lane = LANE + 2 + WallPlanner.reachOutside(wallSettings, context.pieces()) / 2D;
        if (scale >= 1 || yard.widest(CompoundYard.OUTER) * (1 - scale) < lane) {
            return false;
        }
        WallGate gate = enclosures.getFirst().gate();
        LayoutBounds area = yard.area();
        int[] around = yard.awayFromWalls();
        List<WallCorner> ward = null;
        double best = -Double.MAX_VALUE;
        for (int x = area.minX(); x <= area.maxX(); x += 2) {
            for (int z = area.minZ(); z <= area.maxZ(); z += 2) {
                int toWall = yard.toWall(CompoundYard.OUTER, x, z);
                if (toWall * (1 - scale) < lane) {
                    continue;
                }
                double score = settings.getMainPlace() == MainPlace.HIGH_GROUND ? height(x, z) - 0.03D * Math.abs(gate.sideways(x, z)) - 0.02D * gate.ahead(x, z)
                        : -0.5D * gate.ahead(x, z) - 0.2D * Math.abs(gate.sideways(x, z));
                if (score <= best) {
                    continue;
                }
                List<WallCorner> inner = smaller(loop, x, z, scale);
                if (WallLoop.barred(inner, (atX, atZ) -> yard.room(around, atX, atZ) < lane - 1) == 0) {
                    best = score;
                    ward = inner;
                }
            }
        }
        if (ward == null) {
            return false;
        }
        BlockFace favoured = rng.nextDouble() < TURNED_WARD ? gate.out().turned(rng.nextBoolean() ? 1 : 3) : gate.out();
        return enclose(ward, wallSettings, favoured, rng);
    }

    private List<WallCorner> smaller(List<WallCorner> loop, int middleX, int middleZ, double scale) {
        List<WallCorner> smaller = new ArrayList<>();
        for (WallCorner corner : loop) {
            smaller.add(new WallCorner((int) Math.round(middleX + (corner.x() - middleX) * scale), (int) Math.round(middleZ + (corner.z() - middleZ) * scale)));
        }
        return WallLoop.straightened(smaller, context.terrain()::isWater);
    }

    /** The mean height of the ground around a column. */
    private double height(int x, int z) {
        int sum = 0;
        for (int side = -1; side <= 1; side++) {
            for (int along = -1; along <= 1; along++) {
                sum += yard.natural(x + 4 * side, z + 4 * along);
            }
        }
        return sum / 9D;
    }

    private boolean openCloister() {
        IrisCompoundCloister wanted = settings.getCloister();
        int garden = wanted.getGarden() / 2;
        int reach = garden + 1 + wanted.getWalk();
        WallCorner middle = roomiest(reach + 1, reach + contents.deepest() + 2, target(-CLOISTER_ENTRY / 2));
        if (middle == null) {
            return false;
        }
        cloister = new Cloister(middle.x(), middle.z(), garden, wanted.getWalk());
        court = middle;
        courtReach = garden;
        yard.keep(cloister.bounds());
        CloisterDrawing.forEachSill(cloister, yard::bar);
        WallGate gate = enclosures.getFirst().gate();
        int from = gate.ahead(middle.x(), middle.z()) + reach;
        int sideways = gate.sideways(middle.x(), middle.z());
        for (int ahead = from; ahead <= from + CLOISTER_ENTRY; ahead++) {
            int x = gate.columnX(ahead, sideways);
            int z = gate.columnZ(ahead, sideways);
            yard.keep(new LayoutBounds(x - 1, z - 1, x + 1, z + 1));
        }
        for (int side = -1; side <= 1; side += 2) {
            yard.visit(middle.x() + side * (garden + 2), middle.z());
            yard.visit(middle.x(), middle.z() + side * (garden + 2));
        }
        return standInMiddle();
    }

    private boolean openCourt() {
        PieceDraw.Option center = contents.center();
        int reach = Math.max(LEAST_COURT, center == null ? 0 : Math.max(center.size().width(), center.size().depth()) / 2 + COURT_EDGE);
        WallCorner middle = roomiest(reach, Integer.MAX_VALUE, target(0));
        if (middle == null) {
            return false;
        }
        court = middle;
        courtReach = reach;
        yard.keep(new LayoutBounds(court.x(), court.z(), court.x(), court.z()).grown(reach));
        return standInMiddle();
    }

    private boolean standInMiddle() {
        PieceDraw.Option center = contents.center();
        if (center == null) {
            return true;
        }
        BlockFace front = enclosures.getFirst().gate().out();
        LayoutBounds plot = center.size().footprint(court.x(), court.z(), front);
        if (cloister != null && !new LayoutBounds(court.x(), court.z(), court.x(), court.z()).grown(cloister.garden() - 1).contains(plot)) {
            return true;
        }
        stand(new Stand(center, plot, court.x(), court.z(), front, CompoundYard.OUTER), false);
        return true;
    }

    /** The middle of the yard, or of what the main building leaves of it before its door, {@code ahead} blocks closer to the gate. */
    private WallCorner target(int ahead) {
        WallGate gate = enclosures.getFirst().gate();
        LayoutBounds area = yard.area();
        int x = (area.minX() + area.maxX()) / 2;
        int z = (area.minZ() + area.maxZ()) / 2;
        if (main != null) {
            WallCorner inside = enclosures.getFirst().wall().inside(gate);
            x = (main.columnX(1, 0) + inside.x()) / 2;
            z = (main.columnZ(1, 0) + inside.z()) / 2;
        }
        return new WallCorner(x + gate.out().stepX() * ahead, z + gate.out().stepZ() * ahead);
    }

    /** The column with the most room around it, and close to where one would like it; null when none has {@code least} blocks. */
    private WallCorner roomiest(int least, int enough, WallCorner target) {
        int[] room = yard.room(CompoundYard.OUTER);
        LayoutBounds area = yard.area();
        WallCorner best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                int free = yard.room(room, x, z);
                double score = Math.min(free, enough) - 0.35D * Distance.of(x - target.x(), z - target.z());
                if (free > least && score > bestScore) {
                    bestScore = score;
                    best = new WallCorner(x, z);
                }
            }
        }
        return best;
    }

    /** Whether the ward has a place for each building that has to be in it. It is filled last, which is not worth getting to when it has none even now. */
    private boolean hasWardRoom() {
        Taste alongWall = alongWall(CompoundYard.INNER);
        for (PieceDraw.Option option : contents.wardBuildings().subList(0, Math.min(contents.leastWardBuildings(), contents.wardBuildings().size()))) {
            if (!yard.hasRoom(option, CompoundYard.INNER, settings.getSpacing(), alongWall)) {
                return false;
            }
        }
        return true;
    }

    private boolean fill(List<PieceDraw.Option> options, int least, int ward, boolean gathered, int most) {
        Taste alongWall = alongWall(ward);
        for (int index = 0; index < options.size(); index++) {
            PieceDraw.Option option = options.get(index);
            Stand stand = gathered && isOnWall(option) ? yard.find(option, ward, settings.getSpacing(), this::besideCloister) : null;
            stand = stand == null ? yard.find(option, ward, settings.getSpacing(), alongWall) : stand;
            if (stand != null) {
                stand(stand, true);
            } else if (index < least || ++missing >= most) {
                return false;
            }
        }
        return true;
    }

    private static boolean isOnWall(PieceDraw.Option option) {
        return option.entry().mayStand(1);
    }

    private void stand(Stand stand, boolean entered) {
        stands.add(stand);
        yard.build(stand, entered);
    }

    private Taste alongWall(int ward) {
        return new Taste() {
            @Override
            public double cost(Stand stand) {
                return wallCost(stand, ward);
            }

            @Override
            public Least least(Stand stand) {
                WallCorner[] back = back(stand);
                WallCorner door = new WallCorner(stand.columnX(1, 0), stand.columnZ(1, 0));
                return (x, z) -> {
                    double behind = behind(back, ward, x, z);
                    return isInZone(stand, behind, ward) ? fromWall(behind) + beforeDoor(ward, door.x() + x, door.z() + z) - 2 * FLUSH - ROUNDING : Double.MAX_VALUE;
                };
            }
        };
    }

    private boolean isInZone(Stand stand, double back, int ward) {
        return stand.option().entry().mayStand(1 - Math.clamp((back - 1) / Math.max(1, yard.widest(ward) - 1), 0, 1));
    }

    private static double fromWall(double back) {
        return 1.4D * (back - 1) + (back > 1.5D && back < 4 ? 2 : 0);
    }

    /** What little room before the door costs. */
    private double beforeDoor(int ward, int doorX, int doorZ) {
        int ahead = yard.toWall(ward, doorX, doorZ);
        return ahead < 6 ? 2.5D * (6 - ahead) : 0;
    }

    /** Along the wall with its back to it, close to its neighbours, on level ground. */
    private double wallCost(Stand stand, int ward) {
        LayoutBounds plot = stand.plot();
        double back = behind(stand, ward);
        if (!isInZone(stand, back, ward)) {
            return Double.MAX_VALUE;
        }
        double cost = fromWall(back) + unevenness(plot) + taste.smooth(stand.x(), stand.z(), 9) * 3;
        cost += beforeDoor(ward, stand.columnX(1, 0), stand.columnZ(1, 0));
        cost += neighbour(stand, 1, ward) + neighbour(stand, -1, ward);
        if (court != null && ward == CompoundYard.OUTER) {
            int toCourtX = court.x() - stand.x();
            int toCourtZ = court.z() - stand.z();
            double facing = (toCourtX * stand.front().stepX() + toCourtZ * stand.front().stepZ()) / Math.max(1, Distance.of(toCourtX, toCourtZ));
            cost += facing < 0.2D ? 3 * (0.2D - facing) : 0;
        }
        return cost;
    }

    /** The middle and the corners of the back of an object. */
    private static WallCorner[] back(Stand stand) {
        int back = -(stand.front().stepX() == 0 ? stand.plot().depth() : stand.plot().width()) + 1;
        int side = (stand.front().stepX() == 0 ? stand.plot().width() : stand.plot().depth()) / 2 - 1;
        return new WallCorner[]{new WallCorner(stand.columnX(back, 0), stand.columnZ(back, 0)), new WallCorner(stand.columnX(back, side), stand.columnZ(back, side)),
                new WallCorner(stand.columnX(back, -side), stand.columnZ(back, -side))};
    }

    /** How far the back of an object is from the wall on average when it is moved by some columns. */
    private double behind(WallCorner[] back, int ward, int x, int z) {
        return (yard.toWall(ward, back[0].x() + x, back[0].z() + z) + yard.toWall(ward, back[1].x() + x, back[1].z() + z) + yard.toWall(ward, back[2].x() + x, back[2].z() + z)) / 3D;
    }

    private double behind(Stand stand, int ward) {
        return behind(back(stand), ward, 0, 0);
    }

    /** Rather flush with the next building or the wall than with a gap nobody can use. */
    private double neighbour(Stand stand, int side, int ward) {
        int half = (stand.front().stepX() == 0 ? stand.plot().width() : stand.plot().depth()) / 2;
        int middle = -(stand.front().stepX() == 0 ? stand.plot().depth() : stand.plot().width()) / 2;
        int gap = 1;
        while (gap < 8 && yard.use(stand.columnX(middle, side * (half + gap)), stand.columnZ(middle, side * (half + gap))) == CompoundYard.Use.OPEN) {
            gap++;
        }
        int free = gap - 1;
        return free <= settings.getSpacing() + 1 ? -FLUSH : free < 4 ? 1.5D : 0;
    }

    private double unevenness(LayoutBounds plot) {
        if (settings.getGround() == SiteGround.LEVEL) {
            return 0;
        }
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 2; z++) {
                int height = yard.natural(plot.minX() + (plot.width() - 1) * x / 2, plot.minZ() + (plot.depth() - 1) * z / 2);
                lowest = Math.min(lowest, height);
                highest = Math.max(highest, height);
            }
        }
        return highest - lowest > MAX_RISE ? Double.MAX_VALUE : 0.6D * Math.max(0, highest - lowest - 1);
    }

    private double mainCost(Stand stand, int ward) {
        WallGate gate = enclosures.get(ward).gate();
        double back = behind(stand, ward);
        double cost = unevenness(stand.plot()) + (back > 1.5D && back < 4 ? 3 : 0)
                + (stand.front() == gate.out() ? 0 : stand.front() == gate.out().opposite() ? 9 : 3);
        int ahead = yard.toWall(ward, stand.columnX(1, 0), stand.columnZ(1, 0));
        cost += ahead < 6 ? 2 * (6 - ahead) : 0;
        if (settings.getMainPlace() == MainPlace.HIGH_GROUND) {
            return cost - 1.6D * height(stand.x(), stand.z()) + 0.05D * Math.abs(gate.sideways(stand.x(), stand.z())) + 0.05D * gate.ahead(stand.x(), stand.z());
        }
        return cost + 1.2D * (back - 1) + 0.35D * Math.abs(gate.sideways(stand.x(), stand.z())) + 0.7D * gate.ahead(stand.x(), stand.z());
    }

    /** With the front on the walk of the cloister. */
    private double besideCloister(Stand stand) {
        LayoutBounds walk = cloister.bounds();
        LayoutBounds plot = stand.plot();
        int gap = switch (stand.front()) {
            case NORTH -> plot.minZ() - walk.maxZ();
            case SOUTH -> walk.minZ() - plot.maxZ();
            case WEST -> plot.minX() - walk.maxX();
            default -> walk.minX() - plot.maxX();
        };
        if (gap != 1) {
            return Double.MAX_VALUE;
        }
        boolean alongX = stand.front().stepX() == 0;
        int from = alongX ? plot.minX() : plot.minZ();
        int to = alongX ? plot.maxX() : plot.maxZ();
        int first = alongX ? walk.minX() : walk.minZ();
        int last = alongX ? walk.maxX() : walk.maxZ();
        int door = alongX ? stand.x() : stand.z();
        if (door < first || door > last) {
            return Double.MAX_VALUE;
        }
        BlockFace out = enclosures.getFirst().gate().out();
        double beyond = Math.max(0, first - from) + Math.max(0, to - last);
        double cost = 0.5D * beyond + unevenness(plot) + neighbour(stand, 1, stand.ward()) + neighbour(stand, -1, stand.ward()) + taste.grain(stand.x(), stand.z());
        if (stand.option() == contents.main()) {
            return cost + 0.4D * Math.abs(door - (first + last) / 2) + (stand.front() == out ? 0 : stand.front() == out.opposite() ? 20 : 4 * taste.grain(stand.front().stepX(), stand.front().stepZ()));
        }
        return cost + (stand.front() == out.opposite() ? 2 : 0);
    }

    CompoundYard yard() {
        return yard;
    }

    /** The outer wall first. */
    List<Enclosure> enclosures() {
        return enclosures;
    }

    List<Stand> stands() {
        return stands;
    }

    boolean isEntered(Stand stand) {
        return stand.option() != contents.center();
    }

    /** The middle of the open yard. */
    WallCorner court() {
        return court;
    }

    int courtReach() {
        return courtReach;
    }

    /** Null when the compound has none. */
    Cloister cloister() {
        return cloister;
    }

    /** How many of the buildings that need not be there found no room. */
    int missing() {
        return missing;
    }
}
