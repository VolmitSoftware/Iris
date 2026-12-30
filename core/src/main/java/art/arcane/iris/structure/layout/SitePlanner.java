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
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.layout.SiteArrangement.Spot;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** Plans one site of an {@link IrisSiteLayout}. */
final class SitePlanner {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final long SIZE_SALT = 101L;
    private static final long OBJECT_SALT = 307L;
    private static final int EDGE = SiteArrangement.EDGE;
    /** How many objects are tried on a spot of a grid: a large one does not fit beside those that stand already. */
    private static final int GRID_DRAWS = 3;
    private static final int SCATTER_TRIES = 48;
    /** How many places a scattered object the site must have is tried on, when it found none before. */
    private static final int NEED_TRIES = 240;
    /** How many of the objects have to find ground, or the site is not placed. */
    private static final double MIN_PLACED = 2 / 3D;
    /** How far the ground of an object is moved to meet that of its neighbours, in blocks. */
    private static final int MAX_MOVED = 3;
    private static final int SMOOTH_REACH = 3;
    private static final double SMOOTH_EDGE = 5D;
    private static final double FLOOR_WEAR = 0.85D;
    private static final double FENCE_WEAR = 0.8D;

    private final IrisSiteLayout settings;
    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final LayoutDraft draft;
    private final PieceDraw objects;
    private final PieceDraw.Option center;
    private final boolean keepsLand;
    /** How the center stands in land that is kept; null on other land and without a center. */
    private final Foothold foothold;
    /** Where the center stands in land that is kept; null on other land and without a center. */
    private IrisPosition footing;
    private final int spacing;
    private final int count;
    private final int limit;
    private final GroundWear wear;
    private final List<Way> ways = new ArrayList<>();
    private final List<Overpass> overpasses = new ArrayList<>();
    private final List<Stand> stands = new ArrayList<>();
    private final RNG rng;
    private SiteArrangement arrangement;
    private SiteArea area;
    private SiteTerraces terraces;
    /** The center, once it stands. */
    private PlannedPiece head;

    SitePlanner(IrisSiteLayout settings, LayoutContext context) {
        this.settings = settings;
        this.context = context;
        this.terrain = context.terrain();
        this.draft = new LayoutDraft(context);
        this.objects = new PieceDraw(settings.getObjects(), context.pieces());
        this.rng = new RNG(context.seed() + OBJECT_SALT);
        this.center = new PieceDraw(settings.getCenter(), context.pieces()).draw(rng, PieceDraw.ANYWHERE);
        this.keepsLand = settings.getGround() == SiteGround.KEEP;
        this.foothold = keepsLand && center != null ? new Foothold(settings, context, center, rng.nextLong()) : null;
        RNG sizes = new RNG(context.seed() + SIZE_SALT);
        this.spacing = roll(settings.getSpacing(), sizes, PackLimits.MIN_SITE_SPACING, PackLimits.MAX_SITE_SPACING);
        this.count = Math.max(objects.minimum(), roll(settings.getCount(), sizes, PackLimits.MIN_SITE_OBJECTS, PackLimits.MAX_SITE_OBJECTS));
        this.limit = context.radius() - SiteGrounds.margin(settings) - EDGE;
        this.wear = GroundWear.of(context);
    }

    LayoutPlan plan() {
        boolean alone = settings.getObjects().isEmpty() && center != null;
        if (objects.isEmpty() && !alone) {
            return context.refuse(LayoutRefusal.NO_OBJECTS);
        }
        if (!context.entersWater() && terrain.isWater(context.x(), context.z())) {
            return context.refuse(LayoutRefusal.WATER);
        }
        if (!settle(count, radius()) && !settle(leastCount(), leastRadius())) {
            return null;
        }
        context.objections().clear();
        shapeArea();
        if (center != null && !stand(center, arrangement.spotOfCenter(area), 0)) {
            return null;
        }
        head = center == null ? null : draft.last();
        List<PlannedPiece> placed = alone ? List.of() : switch (settings.getPattern()) {
            case SCATTER -> scatterObjects();
            case GRID -> fillRows(arrangement.spots());
            case RING, AXIS -> arrange(arrangement.spots());
        };
        if (placed == null) {
            return null;
        }
        complete(placed);
        if (!keepsLand) {
            layPaths(placed);
            fence();
            draft.soften(LayoutDraft.SOFTEN_RISE, settings.getRetaining());
            clearArea();
            overpasses.forEach(over -> over.clear(draft, terrain.minY()));
        }
        if (footing == null) {
            draft.knownAt(area.x(), draft.ground(area.x(), area.z()), area.z());
        } else {
            draft.knownAt(footing.getX(), footing.getY(), footing.getZ());
        }
        return draft.finish();
    }

    /** Arranges the site and finds the ground for it; false when there is none. */
    private boolean settle(int objectCount, double wantedRadius) {
        arrangement = new SiteArrangement(settings, context, objects, center, spacing, objectCount, wantedRadius, limit);
        SiteGrounds.Ground ground = new SiteGrounds(settings, context, arrangement, foothold).settle();
        area = ground == null ? null : ground.area();
        terraces = ground == null ? null : ground.terraces();
        return ground != null;
    }

    private void shapeArea() {
        LayoutBounds bounds = area.bounds();
        if (keepsLand || settings.getGround() == SiteGround.FOLLOW && settings.getFloor() == null) {
            return;
        }
        double[] smooth = settings.getGround() == SiteGround.SMOOTH ? smoothed(bounds) : null;
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                double depth = area.depth(x, z);
                if (depth < 0 || terrain.isWater(x, z) && !(context.entersWater() && settings.getGround() == SiteGround.LEVEL)) {
                    continue;
                }
                int natural = terrain.ground(x, z);
                int y = switch (settings.getGround()) {
                    case FOLLOW, KEEP -> natural;
                    case LEVEL -> terraces.level(area.ahead(x, z));
                    case SMOOTH -> {
                        double even = smooth[(x - bounds.minX()) * bounds.depth() + z - bounds.minZ()];
                        yield (int) Math.round(natural + (even - natural) * Math.min(1, depth / SMOOTH_EDGE));
                    }
                };
                GroundColumn column = new GroundColumn(y, Kind.GROUND, surface(x, z, GroundSurface.NATURAL), settings.getClearance());
                if (settings.getGround() == SiteGround.LEVEL) {
                    draft.shape(x, z, column);
                } else {
                    draft.loosen(x, z, column);
                }
            }
        }
    }

    /** Takes the trees off a site that leaves the land as it is, once the ground around its objects is sloped. */
    private void clearArea() {
        if (settings.getGround() != SiteGround.FOLLOW || settings.getClearance() == 0) {
            return;
        }
        LayoutBounds bounds = area.bounds();
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                if (area.contains(x, z)) {
                    draft.clear(x, z, draft.ground(x, z) + settings.getClearance());
                }
            }
        }
    }

    /** The land with its bumps and dips averaged out, by {@code (x - minX) * depth + z - minZ}. */
    private double[] smoothed(LayoutBounds bounds) {
        int margin = 2 * SMOOTH_REACH;
        LayoutBounds wide = bounds.grown(margin);
        int depth = wide.depth();
        double[] heights = new double[wide.width() * depth];
        for (int x = 0; x < wide.width(); x++) {
            for (int z = 0; z < depth; z++) {
                heights[x * depth + z] = terrain.ground(wide.minX() + x, wide.minZ() + z);
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            heights = averaged(averaged(heights, wide.width(), depth, depth), wide.width(), depth, 1);
        }
        double[] inner = new double[bounds.width() * bounds.depth()];
        for (int x = 0; x < bounds.width(); x++) {
            System.arraycopy(heights, (x + margin) * depth + margin, inner, x * bounds.depth(), bounds.depth());
        }
        return inner;
    }

    /** The heights averaged along x for a stride of {@code depth}, and along z for a stride of 1. */
    static double[] averaged(double[] heights, int width, int depth, int stride) {
        double[] averaged = new double[heights.length];
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                int along = stride == 1 ? z : x;
                int length = stride == 1 ? depth : width;
                double sum = 0;
                int cells = 0;
                for (int near = Math.max(0, along - SMOOTH_REACH); near <= Math.min(length - 1, along + SMOOTH_REACH); near++) {
                    sum += heights[x * depth + z + (near - along) * stride];
                    cells++;
                }
                averaged[x * depth + z] = sum / cells;
            }
        }
        return averaged;
    }

    private GroundSurface surface(int x, int z, GroundSurface natural) {
        IrisMaterialPalette floor = settings.getFloor();
        return floor == null || !area.contains(x, z) || wear.takes(x, z, FLOOR_WEAR) ? natural : GroundSurface.paved(floor);
    }

    /** Puts objects on the pattern's spots, the same one on both sides of an avenue; null when too few of them found ground to stand on. */
    private List<PlannedPiece> arrange(List<Spot> spots) {
        List<PlannedPiece> placed = new ArrayList<>();
        PieceDraw.Option[] pairs = new PieceDraw.Option[settings.getPattern() == SitePattern.AXIS ? spots.size() / 2 : 0];
        int missed = 0;
        int tried = 0;
        for (int index : shuffled(spots.size())) {
            int left = pairs.length > 0 ? (int) Arrays.stream(pairs).filter(Objects::isNull).count() : spots.size() - tried++;
            if (settings.getGaps() > 0 && rng.nextDouble() < settings.getGaps() && left > objects.missing()) {
                continue;
            }
            int before = context.objections().byLand();
            Spot spot = strayed(spots.get(index));
            PieceDraw.Option option = pairs.length > 0 ? pairs[index / 2] : null;
            if (option == null || !objects.allows(option)) {
                option = draw(spot, left);
            }
            if (pairs.length > 0) {
                pairs[index / 2] = option;
            }
            // Where straying pushes it into another object or the fence, it stands in line.
            if (option != null && (stand(option, spot, 0) || stand(option, spots.get(index), 0))) {
                placed.add(draft.last());
            } else if (context.objections().byLand() >= before) {
                missed++;
            }
        }
        return enough(placed, missed);
    }

    /** Fills the rows of a grid. Objects that are larger than its cells go first, since they need the spots around their own as well. */
    private List<PlannedPiece> fillRows(List<Spot> spots) {
        ways.add(new Way(area.worldX(0, area.along()), area.worldZ(0, area.along()), null));
        ways.add(new Way(area.worldX(0, -area.along()), area.worldZ(0, -area.along()), null));
        PieceSize cell = objects.common();
        List<PlannedPiece> placed = new ArrayList<>();
        List<Spot> open = new ArrayList<>();
        for (int index : shuffled(spots.size())) {
            if (settings.getGaps() > 0 && rng.nextDouble() < settings.getGaps()) {
                continue;
            }
            Spot spot = strayed(spots.get(index));
            PieceDraw.Option option = objects.draw(rng, spot.zone());
            if (option != null && (option.size().width() > cell.width() || option.size().depth() > cell.depth()) && stand(option, spot, 0)) {
                placed.add(draft.last());
            } else {
                open.add(spot);
            }
        }
        int missed = 0;
        int left = open.size();
        for (Spot spot : open) {
            left--;
            if (draft.isOccupied(area.worldX(spot.sideways(), spot.ahead()), area.worldZ(spot.sideways(), spot.ahead()))) {
                continue;
            }
            int before = context.objections().byLand();
            boolean stands = false;
            for (int draw = 0; draw < GRID_DRAWS && !stands; draw++) {
                PieceDraw.Option option = draw(spot, left + 1);
                stands = option != null && stand(option, spot, 0);
            }
            if (stands) {
                placed.add(draft.last());
            } else if (context.objections().byLand() >= before) {
                missed++;
            }
        }
        return enough(placed, missed);
    }

    /**
     * The objects that stand; null when that is none, or too few of those the site should have.
     *
     * @param missed how many the land has refused. Those that the others crowd out are not missed, since the site is full then.
     */
    private static List<PlannedPiece> enough(List<PlannedPiece> placed, int missed) {
        return placed.isEmpty() || placed.size() < (placed.size() + missed) * MIN_PLACED ? null : placed;
    }

    /** The spots in a random order, so an entry's minimum does not always end up next to the entrance. */
    private int[] shuffled(int size) {
        int[] order = new int[size];
        for (int index = 0; index < size; index++) {
            int other = rng.nextInt(index + 1);
            order[index] = order[other];
            order[other] = index;
        }
        return order;
    }

    private Spot strayed(Spot spot) {
        int stray = settings.getStray();
        return stray <= 0 ? spot
                : new Spot(spot.sideways() + rng.nextInt(2 * stray + 1) - stray, spot.ahead() + rng.nextInt(2 * stray + 1) - stray, spot.zone());
    }

    private List<PlannedPiece> scatterObjects() {
        List<PlannedPiece> placed = new ArrayList<>();
        ways.add(new Way(area.worldX(0, area.along()), area.worldZ(0, area.along()), null));
        int missed = 0;
        for (int index = 0; index < arrangement.spots().size(); index++) {
            if (settings.getGaps() > 0 && rng.nextDouble() < settings.getGaps()) {
                continue;
            }
            int before = context.objections().byLand();
            boolean stands = false;
            for (int attempt = 0; attempt < SCATTER_TRIES && !stands; attempt++) {
                Spot spot = scattered();
                PieceDraw.Option option = objects.draw(rng, spot.zone());
                stands = option != null && stand(option, spot, spacing);
            }
            if (stands) {
                placed.add(draft.last());
                ways.add(Way.from(draft.last()));
            } else if (context.objections().byLand() >= before) {
                missed++;
            }
        }
        return enough(placed, missed);
    }

    private Spot scattered() {
        double zone = Math.sqrt(rng.nextDouble());
        double angle = rng.nextDouble() * 2 * Math.PI;
        int reach = area.across() - EDGE;
        return new Spot(Math.sin(angle) * zone * reach, Math.cos(angle) * zone * reach, zone);
    }

    /** An object for a spot. Once no more spots are left than objects the site must have, it is one of those, whatever its zone. */
    private PieceDraw.Option draw(Spot spot, int left) {
        PieceDraw.Option option = objects.draw(rng, spot.zone());
        boolean isFree = objects.missing() == 0 || left > objects.missing();
        return isFree || option != null && objects.lacks(option) ? option : objects.missing(rng).getFirst();
    }

    /** Stands what the site must have and has not yet wherever there is room for it, in its zone if possible, and the smallest that fits. */
    private void complete(List<PlannedPiece> placed) {
        if (objects.missing() == 0) {
            return;
        }
        boolean scatters = settings.getPattern() == SitePattern.SCATTER;
        List<Spot> spots = new ArrayList<>(scatters ? Stream.generate(this::scattered).limit(NEED_TRIES).toList() : arrangement.spots());
        for (PieceDraw.Option missing : objects.missing(rng)) {
            for (PieceDraw.Option option : objects.choices(missing)) {
                spots.sort(Comparator.comparing(spot -> !option.stands(spot.zone())));
                for (Spot spot : spots) {
                    if (objects.lacks(option) && stand(option, spot, 0)) {
                        placed.add(draft.last());
                        if (scatters) {
                            ways.add(Way.from(draft.last()));
                        }
                    }
                }
            }
        }
    }

    /** Levels the ground for an object, unless the land is kept, and places it; false when the spot is taken, wet or too uneven. */
    private boolean stand(PieceDraw.Option option, Spot spot, int gap) {
        int x = area.worldX(spot.sideways(), spot.ahead());
        int z = area.worldZ(spot.sideways(), spot.ahead());
        boolean isCenter = option == center;
        PieceSize size = option.size();
        BlockFace face = isCenter ? area.front() : face(spot);
        LayoutBounds plot = size.footprint(x, z, face);
        if (!draft.isFree(plot, gap) || settings.getFence() != null && !area.bounds().grown(-1).contains(plot)) {
            context.objections().add(LayoutRefusal.NO_ROOM);
            return false;
        }
        if (keepsLand) {
            return standAsItIs(option, isCenter ? foothold : new Foothold(settings, context, option, rng.nextLong()), x, z, face);
        }
        if (!context.entersWater() && !draft.isDry(isCenter && settings.getObjects().isEmpty() ? plot.grown(Math.min(0, settings.getShore())) : plot)) {
            context.objections().add(LayoutRefusal.WATER);
            return false;
        }
        if (settings.getPath() != null && !ways.isEmpty() && isInTheWay(new PlannedPiece(option.key(), x, 0, z, face, ProceduralInputs.NONE, 0, plot))) {
            context.objections().add(LayoutRefusal.NO_ROOM);
            return false;
        }
        boolean level = settings.getGround() == SiteGround.LEVEL;
        if (!level && draft.rise(plot) > SiteGrounds.allowedRise(settings, plot)) {
            context.objections().add(LayoutRefusal.TOO_STEEP);
            return false;
        }
        long seed = rng.nextLong();
        int sink = option.entry().getSink();
        PieceOutline outline = level ? PieceOutline.whole(plot)
                : context.outline(new PlannedPiece(option.key(), x, 1 - sink, z, face, context.style(), seed, plot));
        int y = level ? terraces.level(spot.ahead()) : outline.level().isEmpty() ? draft.level(plot) : level(outline);
        int headroom = Math.max(settings.getClearance(), size.height());
        draft.stand(outline.level(), outline.footing(), column -> new GroundColumn(y, Kind.GROUND, surface(GroundWorks.x(column), GroundWorks.z(column),
                outline.covered().contains(column) ? GroundSurface.BARE : GroundSurface.NATURAL), headroom));
        if (settings.getPath() != null && !draft.isHeld(x, z)) {
            // A path finds the height of the object in its middle column.
            draft.shape(x, z, new GroundColumn(y, Kind.GROUND, surface(x, z, GroundSurface.NATURAL), headroom));
        }
        overpasses.add(new Overpass(outline, y, y + size.height()));
        if (!outline.level().isEmpty()) {
            stands.add(new Stand(outline.bounds(), y));
        }
        draft.place(option.key(), size, x, y + 1 - sink, z, face, context.style(), seed);
        if (!isCenter) {
            objects.place(option);
        }
        return true;
    }

    /** The height that levels the ground for an object, brought closer to the heights of the others where a slope between them would be too steep. */
    private int level(PieceOutline outline) {
        LayoutBounds bounds = outline.bounds();
        int level = draft.level(outline.level(), terrain.minY(), terrain.maxY());
        int least = level - MAX_MOVED;
        int most = level + MAX_MOVED;
        for (Stand other : stands) {
            int apart = Math.max(1, bounds.apart(other.bounds()));
            least = Math.clamp(other.y() - apart, least, most);
            most = Math.clamp(other.y() + apart, least, most);
        }
        return draft.level(outline.level(), least, most);
    }

    private boolean standAsItIs(PieceDraw.Option option, Foothold foot, int x, int z, BlockFace face) {
        Foothold.Ground ground = foot.at(x, z, face);
        if (ground.refusal() != null) {
            context.objections().add(ground.refusal());
            return false;
        }
        draft.place(option.key(), option.size(), x, ground.height() + 1 - option.entry().getSink(), z, face, context.style(), foot.seed());
        if (foot == foothold) {
            footing = foot.nearest(x, ground.height(), z, face);
        } else {
            objects.place(option);
        }
        return true;
    }

    /** Whether a scattered object would stand on a way to the middle, or behind another object on its own way there. */
    private boolean isInTheWay(PlannedPiece piece) {
        int beside = (settings.getPathWidth() + 1) / 2;
        Way own = Way.from(piece);
        return ways.stream().anyMatch(way -> way.crosses(piece.plot().grown(beside), area) || way.plot() != null && own.crosses(way.plot().grown(beside), area));
    }

    private BlockFace face(Spot spot) {
        if (settings.getFacing() == SiteFacing.AXIS) {
            return area.front();
        }
        if (settings.getFacing() == SiteFacing.RANDOM) {
            return SIDES[rng.nextInt(SIDES.length)];
        }
        BlockFace front = area.front();
        BlockFace right = front.turned(1);
        BlockFace inward = settings.getPattern() == SitePattern.AXIS || Math.abs(spot.sideways()) > Math.abs(spot.ahead())
                ? spot.sideways() > 0 ? right.opposite() : right
                : spot.ahead() > 0 ? front.opposite() : front;
        return settings.getFacing() == SiteFacing.CENTER ? inward : inward.opposite();
    }

    private void layPaths(List<PlannedPiece> placed) {
        IrisMaterialPalette path = settings.getPath();
        if (path == null) {
            return;
        }
        GroundSurface surface = GroundSurface.paved(path);
        if (settings.getPattern() == SitePattern.SCATTER) {
            for (PlannedPiece piece : placed) {
                draft.approach(piece, area.x(), area.z(), settings.getPathWidth(), surface, surface, settings.getClearance());
            }
        }
        int from = area.along() + approach();
        int fromX = area.worldX(0, from);
        int fromZ = area.worldZ(0, from);
        if (settings.getPattern() == SitePattern.GRID && head != null) {
            draft.approach(head, fromX, fromZ, settings.getPathWidth(), surface, surface, settings.getClearance());
        } else {
            double to = settings.getPattern() == SitePattern.GRID || settings.getPattern() == SitePattern.AXIS ? EDGE - area.along() : 0;
            draft.path(fromX, fromZ, area.worldX(0, to), area.worldZ(0, to), settings.getPathWidth(), surface, surface, settings.getClearance());
        }
        if (settings.getSteps() != null) {
            draft.climb(GroundSurface.paved(settings.getSteps()));
        }
    }

    /** How far the path has to go on past the entrance to meet the land one step at a time. */
    private int approach() {
        int entrance = draft.ground(area.worldX(0, area.along() - EDGE), area.worldZ(0, area.along() - EDGE));
        for (int away = 0; away < LayoutDraft.SOFTEN_REACH; away++) {
            int x = area.worldX(0, area.along() + away);
            int z = area.worldZ(0, area.along() + away);
            if (terrain.isWater(x, z) || Math.abs(terrain.ground(x, z) - entrance) <= away + EDGE) {
                return away;
            }
        }
        return LayoutDraft.SOFTEN_REACH;
    }

    private void fence() {
        IrisLayoutFence fence = settings.getFence();
        if (fence == null) {
            return;
        }
        LongArrayList outline = outline();
        int[] heights = fenceHeights(outline);
        int postSpacing = Math.max(PackLimits.MIN_FENCE_POST_SPACING, fence.getPostSpacing());
        GroundFence run = new GroundFence(fence.getBlocks(), fence.getHeight());
        GroundFence post = fence.getPosts() == null ? run : new GroundFence(fence.getPosts(), fence.getHeight() + 1);
        for (int index = 0; index < outline.size(); index++) {
            int x = GroundWorks.x(outline.getLong(index));
            int z = GroundWorks.z(outline.getLong(index));
            int fromGate = area.ahead(x, z) > 0 && fence.getGate() > 0 ? 2 * Math.abs(area.sideways(x, z)) - fence.getGate() + 1 : Integer.MAX_VALUE;
            if (fromGate <= 0 || terrain.isWater(x, z) || draft.isOccupied(x, z) || wear.takes(x, z, FENCE_WEAR)) {
                continue;
            }
            GroundColumn column = new GroundColumn(heights[index], Kind.GROUND, surface(x, z, GroundSurface.BARE), settings.getClearance(),
                    fromGate <= 2 || index % postSpacing == 0 ? post : run);
            if (heights[index] == draft.ground(x, z) && !draft.isHeld(x, z)) {
                draft.loosen(x, z, column);
            } else {
                draft.shape(x, z, column);
            }
        }
    }

    /** The outermost columns of the site in the order one walks around them. */
    private LongArrayList outline() {
        LayoutBounds bounds = area.bounds();
        LongOpenHashSet left = new LongOpenHashSet();
        long start = 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                if (area.contains(x, z) && isEdge(x, z)) {
                    left.add(GroundWorks.key(x, z));
                    start = GroundWorks.key(x, z);
                }
            }
        }
        LongArrayList walk = new LongArrayList(left.size());
        long at = start;
        while (left.remove(at)) {
            walk.add(at);
            for (BlockFace side : SIDES) {
                long next = GroundWorks.key(GroundWorks.x(at) + side.stepX(), GroundWorks.z(at) + side.stepZ());
                if (left.contains(next)) {
                    at = next;
                    break;
                }
            }
        }
        return walk;
    }

    private boolean isEdge(int x, int z) {
        for (int besideX = x - 1; besideX <= x + 1; besideX++) {
            for (int besideZ = z - 1; besideZ <= z + 1; besideZ++) {
                if (!area.contains(besideX, besideZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The land under the fence with its steps evened to one block, so the fence stays in one piece. */
    private int[] fenceHeights(LongArrayList outline) {
        int[] heights = new int[outline.size()];
        for (int index = 0; index < heights.length; index++) {
            heights[index] = draft.ground(GroundWorks.x(outline.getLong(index)), GroundWorks.z(outline.getLong(index)));
        }
        for (int step = 1; step < 2 * heights.length; step++) {
            int index = step % heights.length;
            int before = heights[(step - 1) % heights.length];
            heights[index] = Math.clamp(heights[index], before - 1, before + 1);
        }
        return heights;
    }

    /** The radius asked for; 0 when it is up to the objects. */
    private double radius() {
        return settings.getRadius() == null ? 0
                : Math.clamp(settings.getRadius().sample(new RNG(context.seed() + SIZE_SALT + 1), 0), PackLimits.MIN_SITE_RADIUS, PackLimits.MAX_SITE_RADIUS);
    }

    private double leastRadius() {
        return settings.getRadius() == null ? 0 : Math.clamp(settings.getRadius().lowest(), PackLimits.MIN_SITE_RADIUS, PackLimits.MAX_SITE_RADIUS);
    }

    private int leastCount() {
        return (int) Math.round(Math.clamp(settings.getCount().lowest(), PackLimits.MIN_SITE_OBJECTS, PackLimits.MAX_SITE_OBJECTS));
    }

    private static int roll(ProceduralValue value, RNG rng, int lowest, int highest) {
        return (int) Math.round(Math.clamp(value.sample(rng, 0), lowest, highest));
    }

    /** What an object stands in, and the height of that. */
    private record Stand(LayoutBounds bounds, int y) {
    }

    /** A straight way from a column to the middle of the site, and the plot of the object it comes from. */
    private record Way(int x, int z, LayoutBounds plot) {
        static Way from(PlannedPiece piece) {
            return new Way(piece.columnX(1, 0), piece.columnZ(1, 0), piece.plot());
        }

        boolean crosses(LayoutBounds plot, SiteArea area) {
            int steps = Math.max(Math.abs(area.x() - x), Math.abs(area.z() - z));
            for (int step = 0; step < steps; step++) {
                if (plot.contains((int) Math.round(x + (double) step * (area.x() - x) / steps), (int) Math.round(z + (double) step * (area.z() - z) / steps))) {
                    return true;
                }
            }
            return false;
        }
    }
}
