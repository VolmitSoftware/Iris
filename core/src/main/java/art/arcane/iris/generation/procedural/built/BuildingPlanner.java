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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Lays out a building. Rooms and stairs are tried until everyone who walks in can reach every room; when nothing works the
 * floors stay whole.
 */
final class BuildingPlanner {
    private static final int ATTEMPTS_PER_WAY = 8;
    private static final double SIDE_WINDOW_SHARE = 0.85;
    private static final double TURRET_WINDOW_SHARE = 0.6;
    /** The blocks of wall between a chimney and the front door with its hood and lights. */
    private static final int BESIDE_DOOR = 2;
    /** What a block more of width is worth to the spot of a chimney, more than all the rest. */
    private static final int WIDE_CHIMNEY = 5;
    /** A wall this long always has windows, whatever its bays rolled. */
    private static final int NO_BLANK_WALL = 5;
    /** Layers of blocks the chimney's wide foot has. */
    private static final int FIREPLACE = 3;
    /** How far behind or before a chimney its wall may be. */
    private static final int FARTHEST_WALL = 4;

    private final BuildingStyle style;
    private final BuildingSizes sizes;
    private final BuildingOutline outline;
    private final List<BayLines> lines = new ArrayList<>();
    private final List<FloorGrid> shells = new ArrayList<>();
    /** Null when the walls stand straight. */
    private final WallLayers layers;

    BuildingPlanner(BuildingStyle style, BuildingSizes sizes, BuildingOutline outline) {
        this.style = style;
        this.sizes = sizes;
        this.outline = outline;
        this.layers = sizes.curve().isStraight() ? null : new WallLayers(outline, sizes);
        BayLines straight = BayLines.of(outline.footprint(), outline.wings(), sizes.bay());
        for (int level = 0; level < outline.storeys(); level++) {
            List<BuildingWing> wings = BuildingPlan.wingsAt(outline, level, sizes);
            shells.add(WallLayers.shellOf(sizes.plot(), wings));
            lines.add(layers == null ? straight : BayLines.of(outline.footprint(), wings, sizes.bay()));
        }
    }

    /** A building in which every room can be reached; null when the floors are too small for their stairs and doors. */
    BuildingPlan plan(RNG rng) {
        BuildingPlan plan = search(rng);
        return plan == null || !sizes.oriels() ? plan : plan.withOriels(new OrielSearch(plan, style, rng).find());
    }

    private BuildingPlan search(RNG rng) {
        for (boolean sideDoors : new boolean[]{true, false}) {
            for (boolean whole : new boolean[]{false, true}) {
                BuildingPlan withNook = null;
                BuildingPlan incomplete = null;
                List<BuildingRoom> missing = List.of();
                for (int attempt = 0; attempt < ATTEMPTS_PER_WAY; attempt++) {
                    BuildingPlan plan = attempt(new RNG(rng.nextLong()), whole, sideDoors, missing);
                    int cutOff = plan == null ? Integer.MAX_VALUE : plan.outOfReach();
                    if (cutOff == 0) {
                        List<BuildingRoom> stillMissing = whole ? List.of() : missingIn(plan);
                        if (stillMissing.isEmpty()) {
                            return plan;
                        }
                        if (incomplete == null || stillMissing.size() < missing.size()) {
                            incomplete = plan;
                            missing = stillMissing;
                        }
                    }
                    withNook = withNook == null && cutOff <= StoreyPlan.NOOK ? plan : withNook;
                }
                if (incomplete != null || withNook != null) {
                    return incomplete != null ? incomplete : withNook;
                }
            }
        }
        return null;
    }

    /** The rooms every building has that this one lacks, one entry for each. */
    private List<BuildingRoom> missingIn(BuildingPlan plan) {
        List<StoreyPlan> storeys = new ArrayList<>(plan.storeys());
        if (plan.basement() != null) {
            storeys.add(plan.basement());
        }
        if (plan.attic() != null) {
            storeys.add(plan.attic());
        }
        List<BuildingRoom> missing = new ArrayList<>();
        for (BuildingRoom kind : style.rooms()) {
            long found = storeys.stream().flatMap(storey -> storey.rooms().stream()).filter(room -> room.kind() == kind).count();
            for (long copy = found; copy < kind.least(); copy++) {
                missing.add(kind);
            }
        }
        return missing;
    }

    /**
     * @param whole     whether every floor is one room
     * @param sideDoors whether doors lead to balconies and flat roofs
     * @param missing   rooms to cut off from larger ones, on the first floor each may be on
     */
    private BuildingPlan attempt(RNG rng, boolean whole, boolean sideDoors, List<BuildingRoom> missing) {
        List<StoreyPlan> storeys = new ArrayList<>();
        int floorY = sizes.raise() - 1;
        for (int level = 0; level < outline.storeys(); level++) {
            storeys.add(new StoreyPlan(level, floorY + level * sizes.storeyHeight(), sizes.storeyHeight(), shells.get(level), lines.get(level)));
        }
        if (layers != null) {
            storeys.forEach(this::markWallsUnder);
        }
        StoreyPlan ground = storeys.getFirst();
        StoreyPlan basement = sizes.basement() ? new StoreyPlan(-1, floorY - sizes.storeyHeight(), sizes.storeyHeight(),
                WallLayers.shellOf(sizes.plot(), List.of(outline.wings().getFirst())), lines.getFirst()) : null;

        WallOpening doorway = placeDoor(ground, rng);
        WallOpening door = outside(doorway);
        if (outline.court() != null) {
            openCourt(ground);
        }
        if (sideDoors && sizes.balcony() && storeys.size() > 1) {
            openBalcony(storeys.get(1), door);
        }
        for (int level = 1; sideDoors && level < storeys.size(); level++) {
            openOntoRoof(storeys.get(level));
        }
        for (int level : sizes.galleries()) {
            if (sideDoors && level < storeys.size()) {
                openGallery(storeys.get(level), rng);
            }
        }
        for (BuildingOutline.Joint joint : outline.joints()) {
            for (StoreyPlan storey : storeys.subList(0, joint.storeys())) {
                storey.keepClear(joint.x() + joint.out().stepX(), joint.z() + joint.out().stepZ());
                storey.keepClear(joint.x() - joint.out().stepX(), joint.z() - joint.out().stepZ());
            }
        }
        for (StoreyPlan storey : storeys) {
            placeWindows(storey, door, rng);
            if (sizes.slanted() > 0) {
                placeSlantedWindows(storey, door, rng);
            }
        }

        List<StairFlight> flights = new ArrayList<>();
        StairFlight below = null;
        if (basement != null) {
            below = climb(basement, ground, null, rng);
            if (below == null) {
                return null;
            }
            basement.startAt(below.entryX(), below.entryZ());
            ground.keepClear(below.landingX(), below.landingZ());
            flights.add(below);
        }
        for (int level = 0; level + 1 < storeys.size(); level++) {
            StairFlight flight = climb(storeys.get(level), storeys.get(level + 1), below, rng);
            if (flight == null) {
                return null;
            }
            storeys.get(level + 1).startAt(flight.landingX(), flight.landingZ());
            flights.add(flight);
            below = flight;
        }

        AtticSearch.Found attic = sizes.attic() ? AtticSearch.find(sizes, style, outline) : null;
        StairFlight up = attic == null ? null : climbUnderRoof(storeys.getLast(), attic, below, rng);
        StoreyPlan underRoof = up == null ? null : attic.storey();
        if (up != null) {
            underRoof.startAt(up.landingX(), up.landingZ());
            flights.add(up);
        }

        List<StoreyPlan> all = new ArrayList<>(storeys);
        if (basement != null) {
            all.add(basement);
        }
        if (underRoof != null) {
            all.add(underRoof);
        }
        List<BuildingRoom> wanted = new ArrayList<>(missing);
        for (StoreyPlan storey : all) {
            int offcuts = wanted.size();
            wanted.removeIf(kind -> kind.allowedOn(levelOf(storey)));
            offcuts -= wanted.size();
            List<BuildingWing> wings = storey == basement ? List.of(outline.wings().getFirst()) : storey == underRoof ? List.of(attic.walls())
                    : BuildingPlan.wingsAt(outline, storey.level(), sizes);
            if (whole) {
                RoomSplitter.leaveWhole(storey);
            } else if (!RoomSplitter.split(storey, wings, storey.lines(), sizes.roomFloor(), offcuts, rng)) {
                return null;
            }
            if (!storey.isConnected()) {
                return null;
            }
            closeWindowsOnInnerWalls(storey);
        }
        ground.rooms().get(ground.roomAt(doorway.run().insideX(doorway.start()), doorway.run().insideZ(doorway.start()))).enter();
        assignRooms(all, rng);
        BuildingPlan.Hearth hearth = placeHearth(storeys, WayIn.to(door, sizes), rng);
        return new BuildingPlan(sizes, outline, basement, List.copyOf(storeys), List.copyOf(flights), door, hearth, layers, List.of(), underRoof);
    }

    /** Walls and seams move from floor to floor, and stairs must not run into those of the next. */
    private void markWallsUnder(StoreyPlan storey) {
        List<BuildingWing> wings = BuildingPlan.wingsAt(outline, storey.level(), sizes);
        storey.shell().each((x, z, value) -> {
            if (value == StoreyPlan.INSIDE && wings.stream().noneMatch(wing -> wing.contains(x, z) && !wing.isEdge(x, z))) {
                storey.seam(x, z);
            }
            if (value == StoreyPlan.INSIDE && layers.at(storey.floorY()).get(x, z) != StoreyPlan.INSIDE) {
                storey.overWall(x, z);
            }
        });
    }

    private WallOpening outside(WallOpening opening) {
        return layers == null ? opening : layers.outside(opening);
    }

    private StairFlight climb(StoreyPlan lower, StoreyPlan upper, StairFlight below, RNG rng) {
        return climb(lower, upper, below, wingsBetween(Math.max(0, lower.level()), upper.level()), layers != null, rng);
    }

    private static StairFlight climb(StoreyPlan lower, StoreyPlan upper, StairFlight below, List<BuildingWing> wings, boolean crooked, RNG rng) {
        StairFlight flight = StairSearch.find(lower, upper, below, wings, crooked, rng);
        if (flight == null) {
            return null;
        }
        lower.keepClear(flight.entryX(), flight.entryZ());
        for (int index = 0; index < flight.steps().size(); index++) {
            StairFlight.Step step = flight.steps().get(index);
            lower.stairsUp(step.x(), step.z());
            if (flight.opens(index)) {
                upper.hole(step.x(), step.z());
            }
        }
        return flight;
    }

    /** The stairs to the floor under the roof, whose walls stand anywhere over the rooms below; null when there is no room for any. */
    private StairFlight climbUnderRoof(StoreyPlan top, AtticSearch.Found attic, StairFlight below, RNG rng) {
        BuildingWing under = BuildingPlan.wingsAt(outline, top.level(), sizes).getFirst();
        markGableWindows(attic.storey());
        return climb(top, attic.storey(), below, List.of(attic.walls().within(under), under), true, rng);
    }

    /** Keeps the windows that {@link BuildingDrawing} puts under the ends of the roof free of walls and furniture. */
    private void markGableWindows(StoreyPlan attic) {
        BuildingWing roofed = BuildingPlan.wingsUnderRoof(outline, sizes, outline.main().storeys() - 1).getFirst();
        int[] window = roofed.gableWindow();
        for (WallRun run : List.copyOf(attic.runs())) {
            boolean end = (run.out() == BlockFace.EAST || run.out() == BlockFace.WEST) == roofed.ridgeEastWest();
            int first = roofed.ridgeEastWest() ? run.startZ() : run.startX();
            if (end && style.windows().chance() > 0 && window[0] >= first && window[1] < first + run.length()) {
                attic.open(new WallOpening(WallOpening.Kind.WINDOW, run, window[0] - first, window[1] - window[0] + 1, attic.floorY() + 2, 2, null, false));
            }
        }
    }

    /** The wings on two floors, each as wide as the narrower floor leaves it. */
    private List<BuildingWing> wingsBetween(int lower, int upper) {
        if (!outline.footprint().onePiece() && layers == null) {
            return outline.wings().stream().filter(wing -> wing.storeys() > upper).toList();
        }
        List<BuildingWing> above = BuildingPlan.wingsAt(outline, upper, sizes);
        List<BuildingWing> under = BuildingPlan.wingsAt(outline, lower, sizes).stream().filter(wing -> wing.storeys() > upper).toList();
        if (layers != null) {
            // Stairs may also start where only the lower floor reaches and end under the upper one.
            return Stream.concat(IntStream.range(0, above.size()).mapToObj(index -> BuildingWing.shared(List.of(under.get(index), above.get(index)))), under.stream()).toList();
        }
        return IntStream.range(0, above.size()).mapToObj(index -> above.get(index).within(under.get(index))).toList();
    }

    private WallOpening placeDoor(StoreyPlan ground, RNG rng) {
        BuildingWing wing = BuildingPlan.wingsAt(outline, 0, sizes).get(outline.doorWing());
        WallRun run = null;
        for (WallRun candidate : ground.runs()) {
            boolean onWing = candidate.out() == BlockFace.SOUTH && candidate.startZ() == wing.maxZ()
                    && candidate.x(candidate.length() / 2) >= wing.minX() && candidate.x(candidate.length() / 2) <= wing.maxX();
            if (onWing && candidate.last() >= candidate.first() && (run == null || candidate.length() > run.length())) {
                run = candidate;
            }
        }
        if (run == null) {
            throw new IllegalArgumentException("No wall for a front door");
        }
        List<WallRun.Bay> bays = run.bays(ground.lines());
        WallRun.Bay bay = bays.get(bays.size() % 2 == 1 || rng.nextBoolean() ? bays.size() / 2 : bays.size() / 2 - 1);
        int width = Math.min(style.door().width(), Math.max(1, run.last() - run.first() - 1));
        int ring = style.door().isRinged() && run.last() - run.first() > width ? 1 : 0;
        int start = Math.clamp(bay.start() + Math.floorDiv(bay.width() - width, 2), run.first() + ring, run.last() - width + 1 - ring);
        if (layers != null) {
            start = outermost(run, start, width, ring, ground.floorY() + 1);
        }
        int height = doorHeight(width);
        WallOpening door = WallOpening.door(WallOpening.Kind.FRONT_DOOR, run, start, width, ground.floorY() + 1, height);
        ground.open(door);
        ground.startAt(run.insideX(start), run.insideZ(start));
        for (int position = start; position <= door.end(); position++) {
            ground.keepClear(run.insideX(position), run.insideZ(position));
        }
        return door;
    }

    private int doorHeight(int width) {
        OpeningShape shape = style.door().shape();
        if (width > 2) {
            return switch (shape) {
                case SQUARE, ARCHED -> Math.clamp(sizes.storeyHeight() - 2, 2, 4);
                case POINTED -> Math.min(4, sizes.storeyHeight() - 1);
                case ROUND -> 3;
            };
        }
        return width == 2 && shape == OpeningShape.ARCHED && sizes.storeyHeight() > 4 ? 3 : 2;
    }

    /**
     * The start of a doorway closest to the wanted one that is not behind the thick of a slanted wall.
     *
     * @param ring blocks of wall it needs on both sides
     */
    private int outermost(WallRun run, int wanted, int width, int ring, int bottom) {
        return IntStream.rangeClosed(run.first() + ring, run.last() - width + 1 - ring).boxed().min(Comparator.comparing((Integer start) -> runsIntoWing(run, start, width, bottom, 2))
                .thenComparingInt(start -> -reachOf(run, start, width, bottom)).thenComparingInt(start -> Math.abs(start - wanted))).orElse(wanted);
    }

    /** Whether the wall of another wing, which moves otherwise than the rooms, ends right before a part of the opening. */
    private boolean runsIntoWing(WallRun run, int start, int width, int bottom, int height) {
        return layers != null && IntStream.range(start, start + width).anyMatch(position -> IntStream.range(bottom, bottom + height).anyMatch(y -> layers.beyond(run, position, y) > FARTHEST_WALL));
    }

    private int reachOf(WallRun run, int start, int width, int bottom) {
        return outside(WallOpening.door(WallOpening.Kind.FRONT_DOOR, run, start, width, bottom, 2)).run().beyond(run);
    }

    /** Opens a door to the court in the walls that face it from the front and from the back. */
    private void openCourt(StoreyPlan ground) {
        for (WallRun run : ground.runs()) {
            int middle = run.length() / 2;
            if ((run.out() == BlockFace.NORTH || run.out() == BlockFace.SOUTH) && outline.facesCourt(run.outsideX(middle), run.outsideZ(middle))) {
                openSide(ground, run, middle, 1);
            }
        }
    }

    /** A door over the front door, or the closest to it where a floor before it can reach out on both sides. */
    private void openBalcony(StoreyPlan storey, WallOpening below) {
        int width = below.width() % 2 == 0 ? 2 : 1;
        // Beside the floor there is room for the eaves or ledges of a wing.
        int beside = 1 + Math.max(1, Math.max(style.roof().overhang(), style.wingRoof().overhang()));
        int x = below.run().x(below.start()) + (below.width() - width) / 2;
        for (WallRun run : storey.runs()) {
            int wanted = x - run.startX();
            if (run.out() != BlockFace.SOUTH || layers == null && run.startZ() != below.run().startZ() || wanted < run.first() || wanted + width - 1 > run.last()) {
                continue;
            }
            IntStream.rangeClosed(run.first(), run.last() - width + 1).boxed().filter(start -> isOpenBefore(storey, run, start - beside, start + width - 1 + beside))
                    .min(Comparator.comparingInt((Integer start) -> Math.abs(start - wanted))).ifPresent(start -> openSide(storey, run, start, width));
            return;
        }
    }

    /** Whether nothing of the building stands before this stretch of a wall as far out as a balcony reaches. */
    private boolean isOpenBefore(StoreyPlan storey, WallRun run, int from, int to) {
        for (int position = from; position <= to; position++) {
            for (int out = 1; out <= FacadeDrawing.PLATFORM_DEPTH; out++) {
                int x = run.x(position) + run.out().stepX() * out;
                int z = run.z(position) + run.out().stepZ() * out;
                if (storey.shell().get(x, z) != StoreyPlan.OPEN_AIR || shells.get(storey.level() - 1).get(x, z) != StoreyPlan.OPEN_AIR) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A door from each wall that stands over a lower wing onto that wing's flat roof. */
    private void openOntoRoof(StoreyPlan storey) {
        for (WallRun run : List.copyOf(storey.runs())) {
            int middle = run.length() / 2;
            BuildingWing roofed = roofedBeside(storey, run, middle);
            if (roofed != null && style.roofOf(roofed, outline).shape() == RoofShape.FLAT && !storey.isOpening(run.x(middle), run.z(middle))
                    && shells.get(storey.level() - 1).get(run.outsideX(middle), run.outsideZ(middle)) == StoreyPlan.INSIDE) {
                openSide(storey, run, middle, 1);
            }
        }
    }

    /** A door in the middle of one side of a tower, to the front more often than not. */
    private void openGallery(StoreyPlan storey, RNG rng) {
        BuildingWing edge = (layers == null ? BuildingPlan.wingsAt(outline, storey.level(), sizes) : layers.wingsAt(storey.floorY())).getFirst().grown(GalleryDrawing.REACH);
        if (!sizes.plot().contains(edge.minX(), 0, edge.minZ()) || !sizes.plot().contains(edge.maxX(), 0, edge.maxZ())) {
            return;
        }
        List<WallOpening> doors = new ArrayList<>();
        for (WallRun run : storey.runs()) {
            int width = run.length() % 2 == 0 ? 2 : 1;
            int start = (run.length() - width) / 2;
            WallOpening door = WallOpening.door(WallOpening.Kind.SIDE_DOOR, run, start, width, storey.floorY() + 1, 2);
            if (run.length() >= width + 2 && isClearBefore(storey, door) && !runsIntoWing(run, start, width, door.bottom(), 2)) {
                doors.add(door);
            }
        }
        if (doors.isEmpty()) {
            return;
        }
        List<WallOpening> front = doors.stream().filter(door -> door.run().out() == BlockFace.SOUTH).toList();
        List<WallOpening> choice = !front.isEmpty() && rng.nextBoolean() ? front : doors;
        WallOpening door = choice.get(rng.i(choice.size()));
        openSide(storey, door.run(), door.start(), door.width());
    }

    /** Whether no turret and no lower roof stands before a door. */
    private boolean isClearBefore(StoreyPlan storey, WallOpening door) {
        return IntStream.rangeClosed(door.start() - 1, door.end() + 1).allMatch(position -> roofedBeside(storey, door.run(), position) == null && IntStream.rangeClosed(1, GalleryDrawing.REACH)
                .allMatch(out -> storey.shell().get(door.run().x(position) + out * door.run().out().stepX(), door.run().z(position) + out * door.run().out().stepZ()) == StoreyPlan.OPEN_AIR));
    }

    private static void openSide(StoreyPlan storey, WallRun run, int start, int width) {
        storey.open(WallOpening.door(WallOpening.Kind.SIDE_DOOR, run, start, width, storey.floorY() + 1, 2));
        for (int position = start; position < start + width; position++) {
            storey.keepClear(run.insideX(position), run.insideZ(position));
        }
    }

    /** A window of its own kind, size and height in every bay. */
    private void placeMixedWindows(StoreyPlan storey, WallOpening door, RNG rng) {
        for (WallRun run : storey.runs()) {
            BuildingWing wing = wingOf(storey, run);
            boolean turret = wing.kind() == BuildingWing.Kind.TURRET;
            double share = turret ? TURRET_WINDOW_SHARE : run.out() == BlockFace.SOUTH ? 1 : SIDE_WINDOW_SHARE;
            List<WallRun.Bay> bays = wing.isSquare() && !turret ? run.bays(storey.lines()) : middleBay(run, storey, wing);
            int always = run.length() >= NO_BLANK_WALL && !bays.isEmpty() ? rng.i(bays.size()) : -1;
            for (int index = 0; index < bays.size(); index++) {
                BuildingWindows kind = Rolled.pick(sizes.mixed(), null, rng);
                WindowLook look = WindowLook.of(kind, rng);
                WallRun.Bay bay = storey.level() == 0 ? besidePorch(run, bays.get(index), door) : bays.get(index);
                int width = Math.min(turret ? 1 : look.width(), bay.width());
                int spare = bay.width() - width;
                int start = bay.start() + spare / 2 + (spare % 2 == 1 ? rng.i(2) : 0);
                boolean low = isOpenDownToFloor(storey, run, start, width, door);
                int height = Math.clamp(look.height(), 1, storey.height() - (low ? 1 : 2));
                int bottom = storey.floorY() + sillRow(height, storey.height(), low, rng);
                boolean opens = Rolled.happens(kind.chance() * share, rng) || index == always && kind.chance() > 0;
                boolean box = Rolled.happens(kind.boxes(), rng);
                if (opens && width > 0 && canOpen(storey, run, start, width, bottom, height)) {
                    storey.open(new WallOpening(WallOpening.Kind.WINDOW, run, start, width, bottom, height, look, box));
                }
            }
        }
    }

    /** The row of a floor a window begins in: the second as in other buildings, or now and then a row lower or higher. */
    private static int sillRow(int height, int storeyHeight, boolean low, RNG rng) {
        List<Integer> rows = Stream.of(2, 2, 1, 3).filter(row -> row + height <= storeyHeight && (row > 1 || low)).toList();
        return rows.get(rng.i(rows.size()));
    }

    /** Whether no roof of a skirt, a porch or a lower wing lies right before the lowest row of a wall. */
    private boolean isOpenDownToFloor(StoreyPlan storey, WallRun run, int start, int width, WallOpening door) {
        return sizes.skirt() == 0 && IntStream.range(start, start + width).noneMatch(position -> roofedBeside(storey, run, position) != null
                || storey.level() == 1 && isUnderPorch(door, run.outsideX(position), run.outsideZ(position)));
    }

    /** A window in the middle of each part of a round wall between two of its straight sides. */
    private void placeSlantedWindows(StoreyPlan storey, WallOpening door, RNG rng) {
        for (BuildingWing wing : BuildingPlan.wingsAt(outline, storey.level(), sizes)) {
            for (int corner = 0; corner < 4 && !wing.isSquare() && !wing.isAddition(); corner++) {
                if (!Rolled.happens(sizes.slanted(), rng)) {
                    continue;
                }
                WindowLook look = sizes.mixed().isEmpty() ? sizes.window() : WindowLook.of(Rolled.pick(sizes.mixed(), null, rng), rng);
                boolean box = Rolled.happens(look.kind().boxes(), rng);
                int height = Math.clamp(look.height(), 1, Math.max(1, storey.height() - 2));
                WallOpening window = onSlant(storey, wing, corner % 2 == 0 ? 1 : -1, corner < 2 ? 1 : -1, look.onSlant(height), box, door);
                if (window != null) {
                    storey.open(window);
                }
            }
        }
    }

    /** The window where the wall is closest to halfway between two straight sides, toward the front or back where it can; null when there is no room. */
    private WallOpening onSlant(StoreyPlan storey, BuildingWing wing, int east, int south, WindowLook look, boolean box, WallOpening door) {
        int bottom = storey.floorY() + 2;
        WallOpening best = null;
        int closest = Integer.MAX_VALUE;
        for (WallRun run : storey.runs()) {
            boolean straight = !middleBay(run, storey, wing).isEmpty();
            for (int position = 0; position < run.length() && !straight; position++) {
                int fromMiddleX = (2 * run.x(position) - wing.minX() - wing.maxX()) * east;
                int fromMiddleZ = (2 * run.z(position) - wing.minZ() - wing.maxZ()) * south;
                int off = 2 * Math.abs(fromMiddleX - fromMiddleZ) + (run.along() == BlockFace.EAST ? 0 : 1);
                if (fromMiddleX > 0 && fromMiddleZ > 0 && off < closest && wing.contains(run.x(position), run.z(position)) && storey.isInside(run.insideX(position), run.insideZ(position)) && !isUnderPorch(door, run.outsideX(position), run.outsideZ(position))
                        && !isBesideOpening(storey, run.x(position), run.z(position)) && !runsIntoWing(run, position, 1, bottom, look.height()) && !isBehindRoof(storey, run, position)) {
                    closest = off;
                    best = new WallOpening(WallOpening.Kind.WINDOW, run, position, 1, bottom, look.height(), look, box);
                }
            }
        }
        return best;
    }

    private static boolean isBesideOpening(StoreyPlan storey, int x, int z) {
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepZ = -1; stepZ <= 1; stepZ++) {
                if (storey.isOpening(x + stepX, z + stepZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean canOpen(StoreyPlan storey, WallRun run, int start, int width, int bottom, int height) {
        return !overlapsDoor(storey, run, start, width) && !runsIntoWing(run, start, width, bottom, height) && !isBehindRoof(storey, run, start)
                && storey.isWall(run.x(start - 1), run.z(start - 1)) && storey.isWall(run.x(start + width), run.z(start + width));
    }

    private void placeWindows(StoreyPlan storey, WallOpening door, RNG rng) {
        if (!sizes.mixed().isEmpty()) {
            placeMixedWindows(storey, door, rng);
            return;
        }
        BuildingWindows windows = style.windows();
        int height = Math.clamp(sizes.window().height(), 1, Math.max(1, storey.height() - 2));
        int bottom = storey.floorY() + 2;
        for (WallRun run : storey.runs()) {
            BuildingWing wing = wingOf(storey, run);
            boolean turret = wing.kind() == BuildingWing.Kind.TURRET;
            List<WallRun.Bay> bays = wing.isSquare() && !turret ? run.bays(storey.lines()) : middleBay(run, storey, wing);
            if (storey.level() == 0 && height > 1) {
                bays = bays.stream().map(bay -> besidePorch(run, bay, door)).toList();
            }
            double chance = windows.chance() * (turret ? TURRET_WINDOW_SHARE : run.out() == BlockFace.SOUTH ? 1 : SIDE_WINDOW_SHARE);
            boolean[] opens = new boolean[bays.size()];
            boolean[] boxes = new boolean[bays.size()];
            for (int index = 0; index < bays.size(); index++) {
                // Bays the same way in from both ends of a wall are alike, which keeps fronts balanced.
                int mirrored = Math.min(index, bays.size() - 1 - index);
                opens[index] = mirrored < index ? opens[mirrored] : Rolled.happens(chance, rng);
                boxes[index] = mirrored < index ? boxes[mirrored] : Rolled.happens(windows.boxes(), rng);
            }
            if (run.length() >= NO_BLANK_WALL && windows.chance() > 0 && wing.isSquare() && !turret && IntStream.range(0, opens.length).noneMatch(index -> opens[index])) {
                Arrays.fill(opens, true);
            }
            for (int index = 0; index < bays.size(); index++) {
                WallRun.Bay bay = bays.get(index);
                int width = fittingWidth(bay.width(), turret ? 1 : sizes.window().width());
                int start = bay.start() + (bay.width() - width) / 2;
                if (opens[index] && width > 0 && canOpen(storey, run, start, width, bottom, height)) {
                    storey.open(new WallOpening(WallOpening.Kind.WINDOW, run, start, width, bottom, height, sizes.window(), boxes[index]));
                }
            }
        }
    }

    /** The longer part of a bay that the roof of the porch leaves in the open; the bay may end up with no width. */
    private WallRun.Bay besidePorch(WallRun run, WallRun.Bay bay, WallOpening door) {
        int longest = 0;
        int start = bay.start();
        int length = 0;
        for (int position = bay.start(); position < bay.start() + bay.width(); position++) {
            length = isUnderPorch(door, run.outsideX(position), run.outsideZ(position)) ? 0 : length + 1;
            if (length > longest) {
                longest = length;
                start = position - length + 1;
            }
        }
        return new WallRun.Bay(start, longest);
    }

    /** Whether the roof of the porch, a block wider than its floor, hangs over the spot. */
    private boolean isUnderPorch(WallOpening door, int x, int z) {
        int beyondWall = z - door.run().z(0);
        return sizes.porch() == BuildingPorch.PORCH && beyondWall > 0 && beyondWall <= FacadeDrawing.PLATFORM_DEPTH + 1
                && x >= door.run().x(door.start()) - 2 && x <= door.run().x(door.end()) + 2;
    }

    /** Whether a lower wing's sloped roof leans against the wall here. */
    private boolean isBehindRoof(StoreyPlan storey, WallRun run, int position) {
        BuildingWing roofed = roofedBeside(storey, run, position);
        return roofed != null && style.roofOf(roofed, outline).shape() != RoofShape.FLAT;
    }

    /** The wing outside the wall that ends right under the floor, so its roof is there; null when there is none. */
    private BuildingWing roofedBeside(StoreyPlan storey, WallRun run, int position) {
        if (storey.level() <= 0) {
            return null;
        }
        for (BuildingWing wing : BuildingPlan.wingsAt(outline, storey.level() - 1, sizes)) {
            if (wing.storeys() == storey.level() && wing.contains(run.outsideX(position), run.outsideZ(position))) {
                return wing;
            }
        }
        return null;
    }

    private BuildingWing wingOf(StoreyPlan storey, WallRun run) {
        int middle = run.length() / 2;
        for (BuildingWing wing : BuildingPlan.wingsAt(outline, storey.level(), sizes)) {
            if (wing.contains(run.x(middle), run.z(middle))) {
                return wing;
            }
        }
        return outline.main();
    }

    /** One bay in the longest straight stretch of each side of a tower or turret. */
    private List<WallRun.Bay> middleBay(WallRun run, StoreyPlan storey, BuildingWing wing) {
        boolean longest = storey.runs().stream().noneMatch(other -> other.out() == run.out() && other.length() > run.length() && wingOf(storey, other).kind() == wing.kind());
        return longest && run.last() >= run.first() ? List.of(new WallRun.Bay(run.first(), run.last() - run.first() + 1)) : List.of();
    }

    /** The widest window up to the wanted width that sits in the middle of the bay and leaves wall beside it where it can. */
    private static int fittingWidth(int bay, int wanted) {
        int most = bay <= 2 ? bay : bay - 2;
        int width = Math.min(wanted, most);
        if ((bay - width) % 2 != 0) {
            width += width + 1 <= most ? 1 : -1;
        }
        return Math.max(bay % 2 == 1 ? 1 : 0, width);
    }

    private boolean overlapsDoor(StoreyPlan storey, WallRun run, int start, int width) {
        int beside = (style.door().width() > 2 || style.door().isRinged()) && storey.level() == 0 && run.out() == BlockFace.SOUTH ? FacadeDrawing.BARN_LEAF : 1;
        for (int position = start - beside; position < start + width + beside; position++) {
            if (position >= 0 && position < run.length() && storey.isOpening(run.x(position), run.z(position))) {
                return true;
            }
        }
        return false;
    }

    private static void closeWindowsOnInnerWalls(StoreyPlan storey) {
        for (WallOpening opening : List.copyOf(storey.openings())) {
            for (int position = opening.start(); position <= opening.end(); position++) {
                if (!opening.isDoor() && storey.roomAt(opening.run().insideX(position), opening.run().insideZ(position)) < 0) {
                    storey.close(opening);
                    break;
                }
            }
        }
    }

    private void assignRooms(List<StoreyPlan> storeys, RNG rng) {
        List<BuildingRoom> kinds = style.rooms();
        int[] used = new int[kinds.size()];
        // Track actual doors. Rooms touching only at a wall are not neighbours.
        java.util.Map<RoomPlan,List<RoomPlan>> neighbours = new java.util.IdentityHashMap<>();
        if (kinds.stream().anyMatch(kind -> !kind.beside().isBlank())) {
            for (StoreyPlan floor : storeys) {
                for (StoreyPlan.InnerDoor door : floor.innerDoors()) {
                    int dx = door.through().stepX(), dz = door.through().stepZ();
                    int a = floor.roomAt(door.x()+dx, door.z()+dz);
                    int b = floor.roomAt(door.x()-dx, door.z()-dz);
                    if (a < 0 || b < 0 || a == b) continue;
                    neighbours.computeIfAbsent(floor.rooms().get(a), ignored -> new ArrayList<>()).add(floor.rooms().get(b));
                    neighbours.computeIfAbsent(floor.rooms().get(b), ignored -> new ArrayList<>()).add(floor.rooms().get(a));
                }
            }
        }
        for (int index = 0; index < kinds.size(); index++) {
            BuildingRoom kind = kinds.get(index);
            for (int copy = 0; copy < kind.least(); copy++) {
                List<RoomPlan> fitting = new ArrayList<>();
                for (StoreyPlan storey : storeys) {
                    for (RoomPlan room : storey.rooms()) {
                        if (room.kind() == null && !room.hall() && kind.fits(room.size(), levelOf(storey), room.entrance())) {
                            fitting.add(room);
                        }
                    }
                }
                if (!fitting.isEmpty()) {
                    if (!kind.beside().isBlank() && fitting.stream().anyMatch(r -> beside(kind, neighbours.get(r)))) {
                        fitting.removeIf(r -> !beside(kind, neighbours.get(r)));
                    }
                    // Rooms a building must have get the space: one about as large as the largest.
                    int largest = fitting.stream().mapToInt(RoomPlan::size).max().getAsInt();
                    fitting.removeIf(room -> room.size() * 4 < largest * 3);
                    fitting.get(rng.i(fitting.size())).use(kind);
                    used[index]++;
                }
            }
        }
        for (StoreyPlan storey : storeys) {
            for (RoomPlan room : storey.rooms()) {
                if (room.kind() == null) {
                    pickRoom(kinds, used, room, levelOf(storey), rng, neighbours.get(room));
                }
            }
        }
    }

    private static boolean beside(BuildingRoom kind, List<RoomPlan> nearby) {
        return nearby != null && !kind.beside().isBlank() && nearby.stream().anyMatch(
                room -> room.kind() != null && kind.beside().equals(room.kind().name()));
    }

    private static int preference(BuildingRoom kind, List<RoomPlan> nearby) {
        return kind.weight() * (beside(kind, nearby) ? 4 : 1);
    }

    private static void pickRoom(List<BuildingRoom> kinds, int[] used, RoomPlan room, RoomLevel level, RNG rng, List<RoomPlan> nearby) {
        int total = 0;
        for (int index = 0; index < kinds.size(); index++) {
            total += isLeft(kinds.get(index), used[index], room, level) ? preference(kinds.get(index), nearby) : 0;
        }
        if (total == 0) {
            usedUp(kinds, room, level).ifPresent(room::use);
            return;
        }
        int roll = rng.i(total);
        for (int index = 0; index < kinds.size(); index++) {
            if (isLeft(kinds.get(index), used[index], room, level)) {
                roll -= preference(kinds.get(index), nearby);
                if (roll < 0) {
                    room.use(kinds.get(index));
                    used[index]++;
                    return;
                }
            }
        }
    }

    /** The kind for a room when the building already has the most of every kind that fits: the one with the highest most, then the highest weight. */
    private static Optional<BuildingRoom> usedUp(List<BuildingRoom> kinds, RoomPlan room, RoomLevel level) {
        return kinds.stream().filter(kind -> kind.fits(room.size(), level, room.entrance()))
                .max(Comparator.comparingInt(BuildingRoom::most).thenComparingInt(BuildingRoom::weight));
    }

    private static boolean isLeft(BuildingRoom kind, int used, RoomPlan room, RoomLevel level) {
        return used < kind.most() && kind.fits(room.size(), level, room.entrance());
    }

    private static RoomLevel levelOf(StoreyPlan storey) {
        return storey.level() < 0 ? RoomLevel.BASEMENT : storey.level() == 0 ? RoomLevel.GROUND : RoomLevel.UPPER;
    }

    /** The spot for the fireplace: an outside wall of its room that carries on through every floor, away from the front. */
    private BuildingPlan.Hearth placeHearth(List<StoreyPlan> storeys, WayIn wayIn, RNG rng) {
        StoreyPlan ground = storeys.getFirst();
        BuildingPlan.Hearth best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        ChimneySearch chimney = sizes.chimney() == null ? null : new ChimneySearch(sizes, storeys, layers, wayIn, rng);
        for (WallRun run : ground.runs()) {
            for (int position = run.first(); position <= run.last(); position++) {
                int insideX = run.insideX(position);
                int insideZ = run.insideZ(position);
                int room = ground.roomAt(insideX, insideZ);
                if (room < 0 || !outline.main().contains(run.x(position), run.z(position)) && !outline.joints().isEmpty() || ground.rooms().get(room).kind() == null || !ground.rooms().get(room).kind().hearth()
                        || !ground.isFree(insideX, insideZ) || run.out() == BlockFace.SOUTH
                        || facesCourt(run, position) || isChimneyInTheWay(wayIn, run, position)) {
                    continue;
                }
                List<BuildingPlan.Column> stack = stackOver(storeys, run, position);
                BuildingPlan.Hearth hearth = stack.isEmpty() ? null : sizes.chimney() == null ? new BuildingPlan.Hearth(run, position, stack, null) : chimney.at(run, position, stack);
                if (hearth == null || isBeforeGallery(storeys, hearth)) {
                    continue;
                }
                double score = rng.nextDouble() * 2 + (run.out() == BlockFace.NORTH ? 0 : 1.5)
                        - Math.abs(position - (run.length() - 1) / 2D) * 0.4 - (ground.isOpening(run.x(position), run.z(position)) ? 0.5 : 0)
                        + (hearth.chimney() == null ? 0 : WIDE_CHIMNEY * hearth.chimney().width());
                if (score > bestScore) {
                    bestScore = score;
                    best = hearth;
                }
            }
        }
        if (best != null) {
            for (StoreyPlan storey : storeys) {
                closeWindowsAt(storey, best);
            }
            ground.keepClear(best.run().insideX(best.position()), best.run().insideZ(best.position()));
        }
        return best;
    }

    /** Whether a wall has the court before it. One that moves may stand some blocks away from it on the ground floor. */
    private boolean facesCourt(WallRun run, int position) {
        return IntStream.rangeClosed(0, layers == null ? 0 : FARTHEST_WALL)
                .anyMatch(out -> outline.facesCourt(run.outsideX(position) + out * run.out().stepX(), run.outsideZ(position) + out * run.out().stepZ()));
    }

    /** Whether the chimney, three blocks wide at its foot, would stand before the front door or crowd it. */
    private static boolean isChimneyInTheWay(WayIn wayIn, WallRun run, int position) {
        for (int foot = position - 1; foot <= position + 1; foot++) {
            if (wayIn.isBefore(run.outsideX(foot), run.outsideZ(foot), wayIn.dressed() + BESIDE_DOOR)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a chimney would stand before the door to a balcony that runs around the building. */
    private boolean isBeforeGallery(List<StoreyPlan> storeys, BuildingPlan.Hearth hearth) {
        for (int level : sizes.galleries()) {
            for (WallOpening opening : level < storeys.size() ? storeys.get(level).openings() : List.<WallOpening>of()) {
                WallOpening door = outside(opening);
                for (int position = door.start() - 1; opening.isDoor() && position <= door.end() + 1; position++) {
                    for (int out = 0; out < GalleryDrawing.REACH; out++) {
                        BuildingPlan.Column before = new BuildingPlan.Column(door.run().outsideX(position), door.run().outsideZ(position)).beside(door.run().out(), out);
                        if (hearth.columns(level * sizes.storeyHeight() + 1).contains(before)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Where a chimney runs up outside the wall past every floor, following walls that move; empty where it can not. */
    private List<BuildingPlan.Column> stackOver(List<StoreyPlan> storeys, WallRun run, int position) {
        BuildingPlan.Column foot = new BuildingPlan.Column(run.outsideX(position), run.outsideZ(position));
        if (layers != null) {
            return curvedStack(foot, run);
        }
        return sizes.plot().contains(foot.x(), 0, foot.z()) && storeys.stream().allMatch(storey -> isStackBeside(storey, foot, run.out())) ? List.of(foot) : List.of();
    }

    /** Whether a chimney outside a wall passes a floor without standing in it. */
    private static boolean isStackBeside(StoreyPlan storey, BuildingPlan.Column at, BlockFace out) {
        int value = storey.shell().get(at.x() - out.stepX(), at.z() - out.stepZ());
        return value == StoreyPlan.OPEN_AIR || value == StoreyPlan.WALL && storey.shell().get(at.x(), at.z()) == StoreyPlan.OPEN_AIR;
    }

    /** The columns right outside the wall in every layer, or straight up where that wall has ended; empty where the plot ends before the chimney does. */
    private List<BuildingPlan.Column> curvedStack(BuildingPlan.Column foot, WallRun run) {
        List<BuildingPlan.Column> stack = new ArrayList<>();
        BuildingPlan.Column at = foot;
        for (int layer = 0; layer <= layers.topY() - layers.groundY(); layer++) {
            int y = layers.groundY() + layer;
            int aside = run.along().stepX() * (sizes.curve().at(layer).east() - sizes.curve().at(layer - 1).east())
                    + run.along().stepZ() * (sizes.curve().at(layer).south() - sizes.curve().at(layer - 1).south());
            at = layer <= FIREPLACE ? at : at.beside(run.along(), aside);
            int off = 0;
            while (layers.covers(at.beside(run.out(), off).x(), y, at.beside(run.out(), off).z())) {
                off++;
            }
            while (off > -FARTHEST_WALL && !layers.covers(at.beside(run.out(), off - 1).x(), y, at.beside(run.out(), off - 1).z())) {
                off--;
            }
            at = off > -FARTHEST_WALL ? at.beside(run.out(), off) : at;
            if (off > FARTHEST_WALL || !sizes.plot().contains(at.x(), 0, at.z()) || stack.size() > FIREPLACE && Math.abs(at.x() - stack.getLast().x()) + Math.abs(at.z() - stack.getLast().z()) > 2) {
                return List.of();
            }
            stack.add(at);
        }
        return List.copyOf(stack);
    }

    /** Closes the windows beside the chimney, and those in other walls that it would stand before. */
    private void closeWindowsAt(StoreyPlan storey, BuildingPlan.Hearth hearth) {
        for (WallOpening opening : List.copyOf(storey.openings())) {
            WallOpening outside = outside(opening);
            if (!opening.isDoor() && IntStream.range(opening.bottom(), opening.bottom() + opening.height())
                    .anyMatch(y -> hearth.chimney() != null ? isBeside(hearth.columns(y - sizes.raise() + 1), outside) : crowds(hearth, hearth.at(y - sizes.raise() + 1), storey.level() == 0 ? 1 : 0, outside))) {
                storey.close(opening);
            }
        }
    }

    /** Whether a wide chimney stands before a window or right beside it. */
    private static boolean isBeside(List<BuildingPlan.Column> chimney, WallOpening window) {
        return IntStream.rangeClosed(window.start(), window.end()).anyMatch(position -> chimney.stream()
                .anyMatch(column -> Math.abs(column.x() - window.run().outsideX(position)) + Math.abs(column.z() - window.run().outsideZ(position)) <= 1));
    }

    /** @param foot blocks the chimney is wider to each side at this height */
    private static boolean crowds(BuildingPlan.Hearth hearth, BuildingPlan.Column chimney, int foot, WallOpening window) {
        BlockFace out = hearth.run().out();
        BlockFace along = hearth.run().along();
        BuildingPlan.Column wall = chimney.beside(out, -1);
        WallRun run = window.run();
        for (int position = window.start(); position <= window.end(); position++) {
            if (run.out() == out && Math.abs(run.x(position) - wall.x()) + Math.abs(run.z(position) - wall.z()) <= 1) {
                return true;
            }
            for (int side = -foot; side <= foot; side++) {
                if (new BuildingPlan.Column(run.outsideX(position), run.outsideZ(position)).equals(chimney.beside(along, side))
                        || new BuildingPlan.Column(run.insideX(position), run.insideZ(position)).equals(wall.beside(along, side))) {
                    return true;
                }
            }
        }
        return false;
    }
}
