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
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.layout.TownFrontage.Spot;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Plans one town of an {@link IrisTownLayout}: a square on level ground, roads out of it, buildings along them from the
 * square outward, then what the streets must have, then gardens, fields and what else stands in the streets. When one of
 * the pieces it must have finds no plot, it is planned anew with that one first. The ground is shaped last, from all of that.
 */
final class TownPlanner {
    private static final long SIZE_SALT = 503L;
    private static final long ROAD_SALT = 521L;
    private static final long BUILDING_SALT = 541L;
    private static final long FIELD_SALT = 557L;
    private static final long NEED_SALT = 563L;
    private static final long FURNITURE_SALT = 569L;
    private static final int EDGE = 4;
    /** How much of its reach a walled town leaves at least to the land outside its gates, and how far its roads lead there at most. */
    private static final int OUTSIDE = 26;
    private static final int FARMLAND = 56;
    /** Free blocks around what stands in the middle of the square. */
    private static final int CENTER_ROOM = 3;
    /** How much the ground of the widest square may rise, one block more for each try with a smaller one. */
    private static final int UNEVEN_SQUARE = 5;
    /** How much of its radius a town keeps on the side it moves to. */
    private static final double KEPT_LAND = 0.6D;
    private static final double SMALL_SQUARE = 3.5D;
    /** How much more land and road a town gets than its buildings fill, since no plot fits everywhere. */
    private static final double SPARE_LAND = 1.9D;
    private static final double SPARE_ROAD = 2.3D;
    private static final int YARD = 6;
    private static final double MIN_BUILT = 0.5D;
    /** How far the plots of a town on a steep hill are dug into it, when gentler ones hold too few houses. */
    private static final int HILL_CUT = TownPlots.MAX_CUT + 3;
    private static final int DRAWS = 3;
    /** How far a slope may lie from the land it leads to, over or under it; what is farther is a cliff and stays one. */
    private static final int CLIFF = 6;
    /** How many others a house on the edge has beside it at most to count as standing alone, and how often a town builds closer by instead. */
    private static final int MOST_ALONE = 1;
    private static final int GATHERINGS = 2;
    /** How many towers would stand along the mouth of a bay in the wall that is too narrow to be left. */
    private static final int BAY = 3;
    private static final int PUSH = 4;
    private static final double LOOSE = 3D;
    private static final double UNORDERED = 0.16D;
    private static final int FIELD_GAP = 2;
    /** How long the way to a field is at most when all land beside the roads is taken, and how much longer it gets with each row of them. */
    private static final int FIELD_PATH = 36;
    private static final int FIELD_ROW = 5;
    /** How far the way to a field may be dug into the land, in blocks. */
    private static final int LEVEL_WAY = 2;
    /** How many tracks a walled town lays to its fields when they do not all find land beside its roads. */
    private static final int MAX_TRACKS = 4;
    private static final int MIN_GARDEN = 4;
    private static final int WIDE_FRONT = 13;
    /** How long the pieces are a road is held inside a wall in, in blocks. */
    private static final int HELD_ROAD = 4;
    private static final double SURFACE_WEAR = 0.85D;

    private final IrisTownLayout settings;
    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final LayoutDraft draft;
    private final TownMap map;
    private final GroundWear wear;
    private final PieceDraw buildings;
    private final PieceDraw furnishing;
    /** What is laid out before all else, because it found no plot when the town was planned before; empty the first time. */
    private final List<IrisLayoutPiece> first;
    private final PieceDraw.Option center;
    private final boolean wary;
    private final int count;
    private final double fewest;
    private final int wantedRoads;
    private final double wantedSquare;
    private final double smallestSquare;
    private final List<Built> built = new ArrayList<>();
    private final List<Worked> worked = new ArrayList<>();
    private final List<Built> furniture = new ArrayList<>();
    private final List<Spot> furnished = new ArrayList<>();
    private double radius;
    private TownSquare square;
    private TownRoads roads;
    private TownPlots plots;
    private TownFrontage frontage;
    private TownWall wall;
    /** How much of what it must have the plan is left without. */
    private int left;

    TownPlanner(IrisTownLayout settings, LayoutContext context) {
        this(settings, context.on(new OpenLand(context.terrain(), context.reach())), false, List.of());
    }

    /** @param wary whether every plot is searched for caves. That is slow, so a town first does without and only then looks under its buildings. */
    private TownPlanner(IrisTownLayout settings, LayoutContext context, boolean wary, List<IrisLayoutPiece> first) {
        this.settings = settings;
        this.wary = wary;
        this.first = first;
        this.context = context;
        this.terrain = context.terrain();
        this.draft = new LayoutDraft(context);
        this.map = new TownMap(context.reach());
        this.wear = GroundWear.of(context);
        this.buildings = new PieceDraw(settings.getBuildings(), context.pieces());
        this.furnishing = new PieceDraw(settings.getFurniture(), context.pieces());
        RNG rng = new RNG(context.seed() + SIZE_SALT);
        this.center = new PieceDraw(settings.getCenter(), context.pieces()).draw(rng, PieceDraw.ANYWHERE);
        long houses = Math.round(roll(settings.getCount(), rng, PackLimits.MIN_TOWN_BUILDINGS, PackLimits.MAX_TOWN_BUILDINGS));
        this.count = (int) Math.max(buildings.minimum(), houses);
        this.fewest = Math.max(1, houses * MIN_BUILT);
        this.wantedRoads = (int) Math.round(roll(settings.getRoads(), rng, PackLimits.MIN_TOWN_ROADS, PackLimits.MAX_TOWN_ROADS));
        double wide = roll(settings.getSquare(), rng, PackLimits.MIN_TOWN_SQUARE, PackLimits.MAX_TOWN_SQUARE) / 2;
        double needed = center == null ? 0 : Math.max(center.size().width(), center.size().depth()) / 2D + CENTER_ROOM;
        this.wantedSquare = Math.max(wide, needed);
        this.smallestSquare = Math.min(wantedSquare, Math.max(SMALL_SQUARE, needed));
    }

    LayoutPlan plan() {
        if (!settle()) {
            return null;
        }
        if (!wary && standsOnCaves()) {
            TownPlanner careful = new TownPlanner(settings, context, true, first);
            LayoutPlan plan = careful.plan();
            left = careful.left;
            return plan;
        }
        if (settings.getWall() != null && !enclose()) {
            return null;
        }
        LayoutPlan fuller = fuller();
        if (fuller != null) {
            return fuller;
        }
        farm();
        roads.trim();
        furnish();
        return draw();
    }

    /** The town planned anew with what it must have laid out before all else; null when it lacks nothing, or as much then. */
    private LayoutPlan fuller() {
        left = furnishing.lacking().size() + buildings.lacking().size();
        // Without houses beyond the least numbers there is none to give up for one it lacks.
        boolean isCrowded = buildings.extra() > 0 && !buildings.lacking().isEmpty();
        if (!first.isEmpty() || furnishing.lacking().isEmpty() && !isCrowded) {
            return null;
        }
        List<IrisLayoutPiece> needed = new ArrayList<>(settings.getFurniture());
        needed.removeIf(piece -> piece.getMin() <= 0);
        needed.addAll(buildings.lacking());
        TownPlanner other = new TownPlanner(settings, context, wary, needed);
        LayoutPlan plan = other.plan();
        return plan != null && other.left < left ? plan : null;
    }

    /** Decides on the square, the roads, the buildings, their gardens and what the streets must have; false when the land has no room for the town. */
    boolean settle() {
        if (buildings.isEmpty()) {
            context.refuse(LayoutRefusal.NO_OBJECTS);
            return false;
        }
        if (!open()) {
            return false;
        }
        context.objections().clear();
        build();
        if (built.size() < fewest) {
            return false;
        }
        equip(furnishing.lacking());
        garden();
        roads.trim();
        return true;
    }

    /** Puts the wall around it; false when the land has no room for that. */
    private boolean enclose() {
        TownOutline outline = outline(TownWall.margin(settings.getWall(), context.pieces()));
        if (outline == null) {
            context.refuse(LayoutRefusal.NO_ROOM);
            return false;
        }
        wall = TownWall.around(outline, settings.getWall(), context, draft, roads, map);
        if (wall == null) {
            return false;
        }
        abandon();
        frontage = new TownFrontage(roads, square, radius, TownRoads.PLAIN + TownRoads.TRACK);
        plots = new TownPlots(context, map, roads, map.reach(), TownPlots.SHORE);
        if (built.size() < fewest) {
            context.refuse(LayoutRefusal.NO_ROOM);
            return false;
        }
        return true;
    }

    /** Leaves out the houses that no road leads to any more. */
    private void abandon() {
        for (Built house : List.copyOf(built)) {
            TownPlot plot = house.plot();
            if (roads.isJoined(plot.pathX(plot.steps()), plot.pathZ(plot.steps()))) {
                continue;
            }
            built.remove(house);
            buildings.remove(house.piece().option());
            plots.free(plot);
            worked.stream().filter(garden -> garden.plot() == plot).forEach(garden -> map.use(garden.bounds(), TownUse.FREE));
            worked.removeIf(garden -> garden.plot() == plot);
        }
        for (Built piece : List.copyOf(furniture)) {
            TownPlot plot = piece.plot();
            if (!roads.isJoined(plot.pathX(plot.steps()), plot.pathZ(plot.steps()))) {
                furniture.remove(piece);
                furnishing.remove(piece.piece().option());
                plots.free(plot);
            }
        }
    }

    /** Finds the square and lays the roads; false when no ground is level enough. */
    private boolean open() {
        double front = buildings.typicalWidth() + middle(settings.getSpacing()) + LOOSE / 2;
        double block = front * (buildings.typicalDepth() + middle(settings.getSetback()) + settings.getRoad().getWidth() / 2D + YARD);
        int room = context.radius() - EDGE - TownRoads.TRACK;
        int limit = settings.getWall() == null ? room : room - OUTSIDE;
        radius = Math.min(limit, wantedSquare + Math.sqrt(count * block * SPARE_LAND / Math.PI));
        TownLand land = new TownLand(context, EDGE);
        double squareRadius = wantedSquare;
        int middle = -1;
        for (int smaller = 0; smaller < 4 && middle < 0; smaller++) {
            squareRadius = wantedSquare + (smallestSquare - wantedSquare) * smaller / 3;
            middle = land.flattest(squareRadius + 1, radius * 0.7D, Math.max(context.radius() / 3D, limit - KEPT_LAND * radius), UNEVEN_SQUARE + smaller);
        }
        if (middle < 0) {
            return false;
        }
        int x = land.x(middle);
        int z = land.z(middle);
        int aside = Math.max(Math.abs(x - context.x()), Math.abs(z - context.z()));
        radius = Math.min(radius, limit - aside / 2D);
        square = new TownSquare(x, z, squareRadius, 0, wear.noise().grain(x, z) * 2 * Math.PI);
        square = new TownSquare(x, z, squareRadius, draft.level(square.bounds()), square.turn());
        for (int columnX = square.bounds().minX(); columnX <= square.bounds().maxX(); columnX++) {
            for (int columnZ = square.bounds().minZ(); columnZ <= square.bounds().maxZ(); columnZ++) {
                if (square.contains(columnX, columnZ)) {
                    map.use(columnX, columnZ, TownUse.SQUARE);
                }
            }
        }
        RNG rng = new RNG(context.seed() + ROAD_SALT);
        roads = new TownRoads(settings, context, land, map, square);
        roads.leave(wantedRoads, radius, settings.getWall() == null ? 0 : Math.clamp((int) (room - radius) - aside, OUTSIDE / 2, FARMLAND), rng);
        double apart = 2 * (buildings.typicalDepth() + middle(settings.getSetback())) + settings.getRoad().getWidth();
        roads.branch(radius, count * front * SPARE_ROAD, apart, rng);
        int margin = settings.getWall() == null ? 0 : TownWall.margin(settings.getWall(), context.pieces());
        plots = new TownPlots(context, map, roads, room(), settings.getWall() == null ? TownPlots.SHORE : margin + TownOutline.shore(margin));
        frontage = new TownFrontage(roads, square, radius, TownRoads.PLAIN + TownRoads.TRACK);
        return true;
    }

    /** Puts buildings on the spots from the square outward, the ones the town must have first. */
    private void build() {
        RNG rng = new RNG(context.seed() + BUILDING_SALT);
        List<Spot> spots = new ArrayList<>();
        for (Spot spot : frontage.spots()) {
            if (spot.distance() <= radius && spot.isSquare()) {
                spots.add(spot);
            }
        }
        spots.sort(Comparator.comparingDouble(this::order));
        if (!first.isEmpty()) {
            begin(spots, rng);
        }
        fill(spots, rng);
        for (int pass = 0; settings.getWall() != null && gather(); pass++) {
            if (pass < GATHERINGS) {
                TownHull hull = TownHull.around(plots());
                fill(spots.stream().filter(spot -> hull.contains(spot.x(), spot.z())).toList(), rng);
            }
        }
    }

    /** Lays out what found no plot when the town was planned before, while all of the land is free. */
    private void begin(List<Spot> spots, RNG rng) {
        equip(first);
        List<PieceDraw.Option> missing = buildings.missing(rng);
        missing.sort(Comparator.comparingInt(option -> -option.size().width() * option.size().depth()));
        for (PieceDraw.Option option : missing) {
            boolean stands = first.contains(option.entry());
            while (stands && buildings.lacks(option)) {
                stands = require(option, spots, false, TownPlots.MAX_CUT, rng);
            }
        }
        squeeze(first, spots, HILL_CUT, rng);
    }

    /** Builds what the town must have and has not yet, as small as it comes, whichever of its objects fits. */
    private void squeeze(List<IrisLayoutPiece> wanted, List<Spot> spots, int cut, RNG rng) {
        for (PieceDraw.Option missing : buildings.missing(rng)) {
            if (!wanted.contains(missing.entry())) {
                continue;
            }
            for (PieceDraw.Option option : buildings.choices(missing)) {
                boolean stands = true;
                while (stands && buildings.lacks(option) && built.size() < count) {
                    stands = require(option, spots, true, cut, rng);
                }
            }
        }
    }

    /** Builds on the spots until the town has its houses, first those it must have. */
    private void fill(List<Spot> spots, RNG rng) {
        List<PieceDraw.Option> missing = buildings.missing(rng);
        while (!missing.isEmpty() && built.size() < count) {
            boolean any = false;
            for (PieceDraw.Option option : missing) {
                any |= require(option, spots, false, TownPlots.MAX_CUT, rng);
            }
            missing = any ? buildings.missing(rng) : List.of();
        }
        fill(spots, false, TownPlots.MAX_CUT, rng);
        fill(spots, true, TownPlots.MAX_CUT + 1, rng);
        if (built.size() < fewest) {
            fill(spots, true, HILL_CUT, rng);
        }
        squeeze(buildings.lacking(), spots, TownPlots.MAX_CUT + 1, rng);
    }

    /** Gives up the houses that stand so far out with hardly another beside them that the wall would reach out just for them; false when there are none. */
    private boolean gather() {
        int before = built.size();
        for (Built lone = lone(); lone != null; lone = lone()) {
            built.remove(lone);
            buildings.remove(lone.piece().option());
            plots.free(lone.plot());
        }
        if (built.size() == before) {
            return false;
        }
        roads.release();
        built.forEach(house -> roads.lead(house.plot()));
        return true;
    }

    /** The house that makes the way around the town longest for next to nothing; null when all stand together. */
    private Built lone() {
        int spacing = settings.getWall().getTowers().getSpacing();
        List<LayoutBounds> all = plots();
        double around = TownHull.around(all).length();
        double most = spacing;
        Built lone = null;
        for (Built house : built) {
            LayoutBounds plot = house.plot().bounds();
            LayoutBounds near = plot.grown(spacing);
            if (all.stream().filter(other -> near.intersects(other, 0)).count() > MOST_ALONE + 1) {
                continue;
            }
            double saved = around - TownHull.around(all.stream().filter(other -> other != plot).toList()).length();
            if (saved > most) {
                most = saved;
                lone = house;
            }
        }
        return lone;
    }

    /** The land of the square and of every house. */
    private List<LayoutBounds> plots() {
        List<LayoutBounds> all = new ArrayList<>();
        all.add(square.bounds());
        built.forEach(house -> all.add(house.plot().bounds()));
        return all;
    }

    /**
     * @param small whether it builds the smallest houses of every kind, for the land that holds no others
     * @param cut   how far their ground may be moved
     */
    private void fill(List<Spot> spots, boolean small, int cut, RNG rng) {
        for (Spot spot : spots) {
            for (int draw = 0; draw < DRAWS && built.size() < count; draw++) {
                PieceDraw.Option option = buildings.draw(rng, spot.zone());
                if (option == null || stand(option, spot, small, cut, rng)) {
                    break;
                }
            }
        }
    }

    /** From the square outward, but not evenly: one side of a road fills before another. */
    private double order(Spot spot) {
        double patch = wear.noise().grain(Math.floorDiv((int) Math.round(spot.x() + 4 * spot.outX()), 24), Math.floorDiv((int) Math.round(spot.z() + 4 * spot.outZ()), 24));
        return spot.distance() * (1 + UNORDERED * patch);
    }

    /** Places a building the town must have in its zone, or anywhere when there is no room there. */
    private boolean require(PieceDraw.Option option, List<Spot> spots, boolean small, int cut, RNG rng) {
        for (int pass = 0; pass < 2; pass++) {
            for (Spot spot : spots) {
                if ((pass > 0 || option.stands(spot.zone())) && stand(option, spot, small, cut, rng)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean standsOnCaves() {
        terrain.expectCavesUnder(built.stream().map(building -> building.plot().bounds()).toList());
        return built.stream().anyMatch(building -> isHollow(building.plot()));
    }

    private boolean isHollow(TownPlot plot) {
        return terrain.isHollow(plot.bounds(), plot.y());
    }

    private boolean stand(PieceDraw.Option option, Spot spot, boolean small, int cut, RNG rng) {
        SizedPiece piece = small ? SizedPiece.smallest(option, context) : SizedPiece.roll(option, context, rng);
        int gap = Math.max(0, (int) Math.round(settings.getSpacing().at(spot.zone()) + rng.nextDouble() * LOOSE * spot.zone()));
        int setback = Math.max(1, (int) Math.round(settings.getSetback().at(spot.zone())));
        boolean follows = option.entry().isFollowGround();
        TownPlot plot = plots.facing(spot, piece.size(), setback, PUSH, gap, cut, follows);
        FieldGround ground = plot == null || !follows ? null : FieldGround.along(plot, terrain, TownPlots.MAX_CUT);
        if (plot == null || follows && ground == null) {
            return false;
        }
        if (wary && isHollow(plot)) {
            context.objections().add(LayoutRefusal.HOLLOW_GROUND);
            return false;
        }
        plots.take(plot, TownUse.BUILDING);
        buildings.place(option);
        built.add(new Built(piece, plot, rng.nextLong(), ground));
        roads.lead(plot);
        return true;
    }

    private void garden() {
        if (settings.getGardens().isEmpty()) {
            return;
        }
        RNG rng = new RNG(context.seed() + FIELD_SALT + 1);
        FieldDraw gardens = new FieldDraw(settings.getGardens());
        for (Built house : built) {
            IrisTownField garden = rng.nextDouble() < settings.getGardenChance()
                    ? gardens.draw(rng, Math.min(1, square.distance(house.plot().x(), house.plot().z()) / radius)) : null;
            if (garden == null) {
                continue;
            }
            int depth = size(garden.getDepth(), rng);
            FieldGround ground = plots.behind(house.plot(), depth, Math.min(depth, MIN_GARDEN));
            if (ground != null) {
                plots.take(ground, house.plot());
                gardens.place(garden);
                worked.add(new Worked(garden, ground.bounds(), house.plot(), true, rng.nextLong(), ground));
            }
        }
    }

    /**
     * The line a wall takes around everything {@link #settle} decided on. Only main roads cross it, each once unless it
     * bridges water; null when the land has no room for one. Fields are laid out later and may lie on both sides.
     *
     * @param margin how many blocks are kept between them and the wall
     */
    TownOutline outline(int margin) {
        List<LayoutBounds> held = new ArrayList<>();
        held.add(square.bounds());
        built.forEach(house -> held.add(house.plot().bounds()));
        furniture.forEach(piece -> held.add(piece.plot().bounds()));
        worked.stream().filter(Worked::garden).forEach(garden -> held.add(garden.bounds()));
        for (TownRoad road : roads.roads()) {
            int last = road.leaves() ? road.used() : road.end();
            for (int sample = 0; sample <= last; sample += HELD_ROAD) {
                int x = (int) Math.round(road.x(sample));
                int z = (int) Math.round(road.z(sample));
                held.add(new LayoutBounds(x, z, x, z).grown(HELD_ROAD / 2));
            }
        }
        return TownOutline.around(held, margin, TownWall.drop(settings.getWall()), BAY * settings.getWall().getTowers().getSpacing(), terrain, room(), roads.roads());
    }

    /** Where the line of a wall may run, or the town may lie when it has none. */
    private LayoutBounds room() {
        return settings.getWall() == null ? context.reach() : context.reach().grown(-WallPlanner.reachOutside(settings.getWall(), context.pieces()));
    }

    private void farm() {
        if (settings.getFields().isEmpty()) {
            return;
        }
        RNG rng = new RNG(context.seed() + FIELD_SALT);
        FieldDraw fields = new FieldDraw(settings.getFields());
        int wanted = (int) Math.round(roll(settings.getFieldCount(), rng, PackLimits.MIN_TOWN_FIELDS, PackLimits.MAX_TOWN_FIELDS));
        int left = wanted - till(fields, spotsForFields(null, rng), wanted, rng);
        for (int track = 0; track < MAX_TRACKS && left > 0 && wall != null; track++) {
            TownRoad laid = roads.track(this::isTaken);
            if (laid == null) {
                return;
            }
            left -= till(fields, spotsForFields(laid, rng), left, rng);
        }
    }

    /** Whether a track to the fields may not lie at a column. */
    private boolean isTaken(int x, int z) {
        TownUse use = map.at(x, z);
        return use != TownUse.FREE && use != TownUse.ROAD || wall.holds(x, z);
    }

    /** The spots outside the wall that fields can face, in any order; {@code only} those along one road, or along all when that is null. */
    private List<Spot> spotsForFields(TownRoad only, RNG rng) {
        List<Spot> spots = new ArrayList<>(new TownFrontage(roads, square, radius, TownRoads.PLAIN).spots());
        spots.removeIf(spot -> !spot.isSquare() || only != null && spot.road() != only || spot.road() != null && spot.road().end() < 0 || wall != null && wall.holds(spot.x(), spot.z()));
        for (int index = spots.size() - 1; index > 0; index--) {
            spots.set(index, spots.set(rng.nextInt(index + 1), spots.get(index)));
        }
        return spots;
    }

    /** Lays large fields beside the roads, then smaller ones, then some behind those. */
    private int till(FieldDraw fields, List<Spot> spots, int wanted, RNG rng) {
        int laid = till(fields, spots, wanted, FieldKind.LARGE, 1, rng);
        for (int away = 1; away <= FIELD_PATH && laid < wanted; away += FIELD_ROW) {
            laid += till(fields, spots, wanted - laid, FieldKind.SMALL, away, rng);
        }
        return laid;
    }

    /**
     * Lays fields where the land has room for them.
     *
     * @param away how long the way to them from the road is
     * @return how many there were
     */
    private int till(FieldDraw fields, List<Spot> spots, int wanted, FieldKind kind, int away, RNG rng) {
        int laid = 0;
        for (Spot spot : spots) {
            if (laid >= wanted) {
                break;
            }
            IrisTownField field = fields.draw(rng, spot.zone());
            if (field == null) {
                continue;
            }
            PieceSize size = kind == FieldKind.LARGE ? new PieceSize(size(field.getWidth(), rng), size(field.getDepth(), rng), 1, 0)
                    : new PieceSize(size(field.getWidth().lowest()), size(field.getDepth().lowest()), 1, 0);
            TownPlot plot = plots.facing(spot, size, away, PUSH, FIELD_GAP, kind.cut, true);
            FieldGround ground = plot == null || !isLevelWay(plot) ? null : FieldGround.along(plot, terrain, TownPlots.MAX_CUT);
            if (ground != null) {
                plots.take(plot, TownUse.FIELD);
                fields.place(field);
                worked.add(new Worked(field, plot.bounds(), plot, false, rng.nextLong(), ground));
                roads.lead(plot);
                laid++;
            }
        }
        return laid;
    }

    /** Whether the way to a plot needs no digging worth mentioning. */
    private boolean isLevelWay(TownPlot plot) {
        for (int away = 0; away < plot.steps(); away++) {
            if (Math.abs(terrain.ground(plot.pathX(away), plot.pathZ(away)) - plot.pathY(away)) > LEVEL_WAY) {
                return false;
            }
        }
        return true;
    }

    /** Stands what the streets must have beside them, before gardens and fields take the land. */
    private void equip(List<IrisLayoutPiece> wanted) {
        if (furnishing.lacking().stream().noneMatch(wanted::contains)) {
            return;
        }
        built.forEach(house -> plots.clearFront(house.plot()));
        RNG rng = new RNG(context.seed() + NEED_SALT);
        List<Spot> spots = new ArrayList<>(frontage.spots());
        spots.removeIf(spot -> spot.distance() > radius);
        spots.sort(Comparator.comparingDouble(Spot::distance));
        for (PieceDraw.Option option : furnishing.missing(rng)) {
            boolean stands = wanted.contains(option.entry());
            while (stands && furnishing.lacks(option)) {
                stands = equip(furnishing.choices(option), spots, rng);
            }
        }
    }

    /** Stands one of the objects in its zone where the land is level, then where it has to be dug or lies back from the road, then anywhere, at last with the ground cut deep. */
    private boolean equip(List<PieceDraw.Option> choices, List<Spot> spots, RNG rng) {
        for (int pass = 0; pass < 4; pass++) {
            int cut = pass < 3 ? TownPlots.MAX_CUT : HILL_CUT;
            for (PieceDraw.Option option : choices) {
                for (Spot spot : spots) {
                    if (pass < 2 && !option.stands(spot.zone()) || pass == 0 && isCrowded(spot)) {
                        continue;
                    }
                    TownPlot plot = pass == 0 ? plots.facing(spot, option.size(), 0, 0, 0, 1, false) : plots.facing(spot, option.size(), 0, PUSH, 1, cut, false);
                    if (plot != null) {
                        furnish(option, spot, plot, rng);
                        roads.lead(plot);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void furnish() {
        if (furnishing.isEmpty()) {
            return;
        }
        built.forEach(house -> plots.clearFront(house.plot()));
        RNG rng = new RNG(context.seed() + FURNITURE_SALT);
        List<Spot> spots = new ArrayList<>(frontage.spots());
        spots.sort(Comparator.comparingDouble(Spot::distance));
        for (Spot spot : spots) {
            boolean ends = spot.road() != null && spot.road().strength(spot.sample()) < 1;
            if (ends || isCrowded(spot) || rng.nextDouble() < 0.3D) {
                continue;
            }
            PieceDraw.Option option = furnishing.draw(rng, spot.zone());
            TownPlot plot = option == null ? null : plots.facing(spot, option.size(), 0, 0, 0, 1, false);
            if (plot != null) {
                furnish(option, spot, plot, rng);
            }
        }
    }

    private void furnish(PieceDraw.Option option, Spot spot, TownPlot plot, RNG rng) {
        plots.take(plot, TownUse.FURNITURE);
        furnishing.place(option);
        furniture.add(new Built(SizedPiece.roll(option, context, rng), plot, rng.nextLong(), null));
        furnished.add(spot);
    }

    /** Whether other furniture stands nearer than the town spaces it. */
    private boolean isCrowded(Spot spot) {
        double apart = settings.getFurnitureSpacing().at(spot.zone());
        return furnished.stream().anyMatch(other -> Math.hypot(other.x() - spot.x(), other.z() - spot.z()) < apart);
    }

    /** Shapes the ground and places everything, from the square and the roads to what stands beside them; null when that leaves it too steep for the wall. */
    private LayoutPlan draw() {
        paveSquare();
        roads.pave(draft);
        List<Overpass> overpasses = built.stream().map(this::ground).toList();
        built.forEach(house -> loosen(house.plot().bounds().grown(1), house.piece().size().height()));
        if (center != null) {
            draft.place(center.key(), center.size(), square.x(), square.level() + 1 - center.entry().getSink(), square.z(),
                    BlockFace.SOUTH.turned(new RNG(context.seed()).nextInt(4)), context.style(), context.seed());
        }
        GroundSurface path = GroundSurface.paved(settings.getLane().getSurface());
        for (Built house : built) {
            int width = house.piece().size().width() >= WIDE_FRONT ? 3 : 1;
            draft.walk(raise(house), width, path);
            path(house.plot(), width);
        }
        TownFields fields = new TownFields(context, draft, wear, settings.getClearance());
        for (Worked field : worked) {
            fields.lay(field);
            if (!field.garden()) {
                path(field.plot(), 1);
            }
        }
        for (Built piece : furniture) {
            PieceOutline outline = outline(piece);
            stand(piece, outline, outline.footing());
            path(piece.plot(), 1);
            raise(piece);
        }
        if (wall != null && !wall.leaveOutTowers()) {
            return context.refuse(LayoutRefusal.TOO_STEEP);
        }
        if (wall != null) {
            wall.raise();
        }
        roads.step(draft);
        draft.soften(CLIFF, settings.getRetaining());
        overpasses.forEach(over -> over.clear(draft, terrain.minY()));
        draft.closeMouths();
        if (wall != null && !wall.closeEnds(roads)) {
            return context.refuse(LayoutRefusal.NO_ROOM);
        }
        if (wall != null) {
            wall.clearObjects();
        }
        int beside = square.z() + (center == null ? 0 : center.size().depth() / 2 + 2);
        draft.knownAt(square.x(), draft.ground(square.x(), beside), beside);
        return draft.finish();
    }

    private void paveSquare() {
        GroundSurface surface = GroundSurface.paved(settings.getSquareSurface() == null ? settings.getRoad().getSurface() : settings.getSquareSurface());
        LayoutBounds bounds = square.bounds();
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                if (square.contains(x, z)) {
                    draft.shape(x, z, new GroundColumn(square.level(), Kind.GROUND, wear.takes(x, z, SURFACE_WEAR) ? GroundSurface.NATURAL : surface, settings.getClearance()));
                }
            }
        }
    }

    /** Shapes the ground a house stands on, and what is between the row before its front and the middle of that, where the path to it ends. */
    private Overpass ground(Built house) {
        TownPlot plot = house.plot();
        int headroom = Math.max(house.piece().size().height(), settings.getClearance());
        if (house.ground() != null) {
            for (int x = plot.bounds().minX(); x <= plot.bounds().maxX(); x++) {
                for (int z = plot.bounds().minZ(); z <= plot.bounds().maxZ(); z++) {
                    draft.shape(x, z, new GroundColumn(house.ground().at(x, z), Kind.GROUND, GroundSurface.BARE, headroom));
                }
            }
            return new Overpass(PieceOutline.NONE, plot.y(), plot.y());
        }
        PlannedPiece piece = piece(house);
        PieceOutline outline = outline(house);
        LongLinkedOpenHashSet footing = outline.footing();
        stand(house, outline, footing);
        int left = 0;
        int right = 0;
        int side = Math.max(plot.bounds().width(), plot.bounds().depth());
        for (int sideways = -side; sideways <= side; sideways++) {
            if (footing.contains(GroundWorks.key(piece.columnX(0, sideways), piece.columnZ(0, sideways)))) {
                left = Math.min(left, sideways);
                right = Math.max(right, sideways);
            }
        }
        for (int sideways = left; sideways <= right; sideways++) {
            int x = piece.columnX(1, sideways);
            int z = piece.columnZ(1, sideways);
            if (!draft.isShaped(x, z) && map.at(x, z) != TownUse.BUILDING && !terrain.isWater(x, z)) {
                draft.shape(x, z, new GroundColumn(plot.y(), Kind.GROUND, GroundSurface.NATURAL, settings.getClearance()));
            }
        }
        return new Overpass(outline, plot.y(), piece.y() + house.piece().size().height() - 1);
    }

    /** What an object needs of the ground, seen from the height it stands at. */
    private PieceOutline outline(Built built) {
        PlannedPiece piece = piece(built);
        return context.outline(new PlannedPiece(piece.key(), piece.x(), piece.y() - built.plot().y(), piece.z(), piece.front(), piece.inputs(), piece.seed(), piece.plot()));
    }

    /** Levels the ground an object stands in, and its middle column, where the path to it finds its height. */
    private void stand(Built built, PieceOutline outline, LongLinkedOpenHashSet footing) {
        TownPlot plot = built.plot();
        int headroom = Math.max(built.piece().size().height(), settings.getClearance());
        draft.stand(outline.level(), footing, column -> new GroundColumn(plot.y(), Kind.GROUND,
                outline.covered().contains(column) ? GroundSurface.BARE : GroundSurface.NATURAL, headroom));
        draft.shape(plot.x(), plot.z(), new GroundColumn(plot.y(), Kind.GROUND, GroundSurface.BARE, headroom));
    }

    private void loosen(LayoutBounds columns, int headroom) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                draft.loosen(x, z, Math.max(headroom, settings.getClearance()));
            }
        }
    }

    private static PlannedPiece piece(Built built) {
        TownPlot plot = built.plot();
        SizedPiece piece = built.piece();
        return new PlannedPiece(piece.option().key(), plot.x(), plot.y() + 1 - piece.option().entry().getSink(), plot.z(), plot.front(), piece.inputs(), built.seed(), plot.bounds());
    }

    private PlannedPiece raise(Built built) {
        PlannedPiece piece = piece(built);
        return built.ground() == null ? draft.place(piece.key(), built.piece().size(), piece.x(), piece.y(), piece.z(), piece.front(), piece.inputs(), piece.seed())
                : draft.drape(built.piece(), piece.x(), piece.z(), piece.front(), piece.seed());
    }

    /** Lays the path from the road to the doorstep of a plot. */
    private void path(TownPlot plot, int width) {
        IrisTownRoad lane = settings.getLane();
        for (int away = 0; away < plot.steps(); away++) {
            int y = plot.pathY(away);
            boolean climbs = lane.getSteps() != null && (away > 0 && plot.pathY(away - 1) < y || plot.pathY(away + 1) < y);
            for (int aside = -(width / 2); aside <= width / 2; aside++) {
                int x = plot.pathX(away) + plot.front().turned(1).stepX() * aside;
                int z = plot.pathZ(away) + plot.front().turned(1).stepZ() * aside;
                TownUse use = map.at(x, z);
                if (aside != 0 && (use != TownUse.FREE || terrain.isWater(x, z))) {
                    continue;
                }
                GroundSurface surface = wear.takes(x, z, SURFACE_WEAR) ? GroundSurface.NATURAL : GroundSurface.paved(climbs ? lane.getSteps() : lane.getSurface());
                draft.shape(x, z, new GroundColumn(y, Kind.GROUND, surface, settings.getClearance()));
            }
        }
    }

    private static double roll(ProceduralValue value, RNG rng, int lowest, int highest) {
        return Math.clamp(value.sample(rng, 0), lowest, highest);
    }

    private static int size(ProceduralValue value, RNG rng) {
        return (int) Math.round(roll(value, rng, PackLimits.MIN_TOWN_FIELD_SIZE, PackLimits.MAX_TOWN_FIELD_SIZE));
    }

    private static int size(double blocks) {
        return (int) Math.round(Math.clamp(blocks, PackLimits.MIN_TOWN_FIELD_SIZE, PackLimits.MAX_TOWN_FIELD_SIZE));
    }

    private static double middle(ProceduralValue curve) {
        return curve.at(0.5D);
    }

    /**
     * An object with its plot.
     *
     * @param ground the land it follows; null when its plot is level
     */
    private record Built(SizedPiece piece, TownPlot plot, long seed, FieldGround ground) {
    }

    /**
     * A field or garden with its land.
     *
     * @param plot the plot of the field itself, or of the house a garden lies behind
     */
    record Worked(IrisTownField field, LayoutBounds bounds, TownPlot plot, boolean garden, long seed, FieldGround ground) {
    }

    /** The fields a town tries to have, the ones it likes best first. */
    private enum FieldKind {
        LARGE(3),
        /** As small as its entry allows, for the land that has room for no others. */
        SMALL(5);

        /** How far a field may lie over its lowest and under its highest column in the middle. */
        private final int cut;

        FieldKind(int cut) {
            this.cut = cut;
        }
    }

    /** Draws fields by weight, within each entry's zone and limit. */
    private static final class FieldDraw {
        private final List<IrisTownField> fields;
        private final int[] laid;

        private FieldDraw(List<IrisTownField> fields) {
            this.fields = fields;
            this.laid = new int[fields.size()];
        }

        private IrisTownField draw(RNG rng, double zone) {
            int total = 0;
            for (int index = 0; index < laid.length; index++) {
                total += weight(index, zone);
            }
            int drawn = total == 0 ? 0 : rng.nextInt(total);
            for (int index = 0; index < laid.length; index++) {
                drawn -= weight(index, zone);
                if (drawn < 0) {
                    return fields.get(index);
                }
            }
            return null;
        }

        private int weight(int index, double zone) {
            IrisTownField field = fields.get(index);
            List<Double> allowed = field.getZone();
            boolean inZone = allowed == null || allowed.size() < 2 || zone >= allowed.get(0) && zone <= allowed.get(1);
            return inZone && (field.getMax() <= 0 || laid[index] < field.getMax()) ? Math.max(1, field.getWeight()) : 0;
        }

        private void place(IrisTownField field) {
            laid[fields.indexOf(field)]++;
        }
    }
}
