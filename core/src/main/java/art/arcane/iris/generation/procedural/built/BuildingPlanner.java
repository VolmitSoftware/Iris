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
import java.util.stream.IntStream;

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
    /** A wall this long always has windows, whatever its bays rolled. */
    private static final int NO_BLANK_WALL = 5;

    private final BuildingStyle style;
    private final BuildingSizes sizes;
    private final BuildingOutline outline;
    private final BayLines lines;
    private final List<FloorGrid> shells = new ArrayList<>();

    BuildingPlanner(BuildingStyle style, BuildingSizes sizes, BuildingOutline outline) {
        this.style = style;
        this.sizes = sizes;
        this.outline = outline;
        this.lines = BayLines.of(outline, sizes.bay());
        for (int level = 0; level < outline.storeys(); level++) {
            shells.add(shellOf(BuildingPlan.wingsAt(outline, level, sizes)));
        }
    }

    /** A building in which every room can be reached; null when the floors are too small for their stairs and doors. */
    BuildingPlan plan(RNG rng) {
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

    private FloorGrid shellOf(List<BuildingWing> wings) {
        FloorGrid shell = FloorGrid.over(sizes.plot(), StoreyPlan.OPEN_AIR);
        shell.each((x, z, ignored) -> {
            if (!isUnder(wings, x, z)) {
                return;
            }
            // Walls that run at an angle may touch by their edges only; square ones have whole corners.
            boolean angled = wings.stream().anyMatch(wing -> !wing.isSquare() && wing.contains(x, z));
            boolean edge = false;
            for (int stepX = -1; stepX <= 1; stepX++) {
                for (int stepZ = -1; stepZ <= 1; stepZ++) {
                    edge |= (!angled || stepX == 0 || stepZ == 0) && !isUnder(wings, x + stepX, z + stepZ);
                }
            }
            shell.set(x, z, edge ? StoreyPlan.WALL : StoreyPlan.INSIDE);
        });
        return shell;
    }

    private static boolean isUnder(List<BuildingWing> wings, int x, int z) {
        for (BuildingWing wing : wings) {
            if (wing.contains(x, z)) {
                return true;
            }
        }
        return false;
    }

    /** The rooms every building has that this one lacks, one entry for each. */
    private List<BuildingRoom> missingIn(BuildingPlan plan) {
        List<StoreyPlan> storeys = new ArrayList<>(plan.storeys());
        if (plan.basement() != null) {
            storeys.add(plan.basement());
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
            storeys.add(new StoreyPlan(level, floorY + level * sizes.storeyHeight(), sizes.storeyHeight(), shells.get(level)));
        }
        StoreyPlan ground = storeys.getFirst();
        StoreyPlan basement = sizes.basement() ? new StoreyPlan(-1, floorY - sizes.storeyHeight(), sizes.storeyHeight(),
                shellOf(List.of(outline.wings().getFirst()))) : null;

        WallOpening door = placeDoor(ground, rng);
        if (outline.court() != null) {
            openCourt(ground);
        }
        if (sideDoors && sizes.balcony() && storeys.size() > 1) {
            openBalcony(storeys.get(1), door);
        }
        for (int level = 1; sideDoors && level < storeys.size(); level++) {
            openOntoRoof(storeys.get(level));
        }
        for (BuildingOutline.Joint joint : outline.joints()) {
            for (StoreyPlan storey : storeys.subList(0, joint.storeys())) {
                storey.keepClear(joint.x() + joint.out().stepX(), joint.z() + joint.out().stepZ());
                storey.keepClear(joint.x() - joint.out().stepX(), joint.z() - joint.out().stepZ());
            }
        }
        for (StoreyPlan storey : storeys) {
            placeWindows(storey, door, rng);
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

        List<StoreyPlan> all = new ArrayList<>(storeys);
        if (basement != null) {
            all.add(basement);
        }
        List<BuildingRoom> wanted = new ArrayList<>(missing);
        for (StoreyPlan storey : all) {
            int offcuts = wanted.size();
            wanted.removeIf(kind -> kind.allowedOn(levelOf(storey)));
            offcuts -= wanted.size();
            List<BuildingWing> wings = storey == basement ? List.of(outline.wings().getFirst())
                    : BuildingPlan.wingsAt(outline, storey.level(), sizes);
            if (whole) {
                RoomSplitter.leaveWhole(storey);
            } else if (!RoomSplitter.split(storey, wings, lines, sizes.roomFloor(), offcuts, rng)) {
                return null;
            }
            if (!storey.isConnected()) {
                return null;
            }
            closeWindowsOnInnerWalls(storey);
        }
        ground.rooms().get(ground.roomAt(door.run().insideX(door.start()), door.run().insideZ(door.start()))).enter();
        assignRooms(all, rng);
        BuildingPlan.Hearth hearth = placeHearth(storeys, WayIn.to(door, sizes), rng);
        return new BuildingPlan(sizes, outline, lines, basement, List.copyOf(storeys), List.copyOf(flights), door, hearth);
    }

    private StairFlight climb(StoreyPlan lower, StoreyPlan upper, StairFlight below, RNG rng) {
        StairFlight flight = StairSearch.find(lower, upper, below, wingsBetween(Math.max(0, lower.level()), upper.level()), rng);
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

    /** The wings on two floors, each as wide as the narrower floor leaves it. */
    private List<BuildingWing> wingsBetween(int lower, int upper) {
        if (!outline.footprint().onePiece()) {
            return outline.wings().stream().filter(wing -> wing.storeys() > upper).toList();
        }
        List<BuildingWing> above = BuildingPlan.wingsAt(outline, upper, sizes);
        List<BuildingWing> under = BuildingPlan.wingsAt(outline, lower, sizes).stream().filter(wing -> wing.storeys() > upper).toList();
        return IntStream.range(0, above.size()).mapToObj(index -> above.get(index).within(under.get(index))).toList();
    }

    private WallOpening placeDoor(StoreyPlan ground, RNG rng) {
        BuildingWing wing = outline.wings().get(outline.doorWing());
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
        List<WallRun.Bay> bays = run.bays(lines);
        WallRun.Bay bay = bays.get(bays.size() % 2 == 1 || rng.nextBoolean() ? bays.size() / 2 : bays.size() / 2 - 1);
        int width = Math.min(style.door().width(), Math.max(1, run.last() - run.first() - 1));
        int start = Math.clamp(bay.start() + Math.floorDiv(bay.width() - width, 2), run.first(), run.last() - width + 1);
        int height = width > 2 ? Math.clamp(sizes.storeyHeight() - 2, 2, 4) : width == 2 && style.door().arched() && sizes.storeyHeight() > 4 ? 3 : 2;
        WallOpening door = new WallOpening(WallOpening.Kind.FRONT_DOOR, run, start, width, ground.floorY() + 1, height, false);
        ground.open(door);
        ground.startAt(run.insideX(start), run.insideZ(start));
        for (int position = start; position <= door.end(); position++) {
            ground.keepClear(run.insideX(position), run.insideZ(position));
        }
        return door;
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
            if (run.out() != BlockFace.SOUTH || run.startZ() != below.run().startZ() || wanted < run.first() || wanted + width - 1 > run.last()) {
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

    private static void openSide(StoreyPlan storey, WallRun run, int start, int width) {
        storey.open(new WallOpening(WallOpening.Kind.SIDE_DOOR, run, start, width, storey.floorY() + 1, 2, false));
        for (int position = start; position < start + width; position++) {
            storey.keepClear(run.insideX(position), run.insideZ(position));
        }
    }

    private void placeWindows(StoreyPlan storey, WallOpening door, RNG rng) {
        BuildingWindows windows = style.windows();
        int height = Math.clamp(sizes.windowHeight(), 1, Math.max(1, storey.height() - 2));
        int bottom = storey.floorY() + 2;
        for (WallRun run : storey.runs()) {
            BuildingWing wing = wingOf(storey, run);
            boolean turret = wing.kind() == BuildingWing.Kind.TURRET;
            List<WallRun.Bay> bays = wing.isSquare() && !turret ? run.bays(lines) : middleBay(run, storey, wing);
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
                int width = fittingWidth(bay.width(), turret ? 1 : sizes.windowWidth());
                int start = bay.start() + (bay.width() - width) / 2;
                if (opens[index] && width > 0 && !overlapsDoor(storey, run, start, width) && !isBehindRoof(storey, run, start)
                        && storey.isWall(run.x(start - 1), run.z(start - 1)) && storey.isWall(run.x(start + width), run.z(start + width))) {
                    storey.open(new WallOpening(WallOpening.Kind.WINDOW, run, start, width, bottom, height, boxes[index]));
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
        int beside = style.door().width() > 2 && storey.level() == 0 && run.out() == BlockFace.SOUTH ? FacadeDrawing.BARN_LEAF : 1;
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
                    pickRoom(kinds, used, room, levelOf(storey), rng);
                }
            }
        }
    }

    private static void pickRoom(List<BuildingRoom> kinds, int[] used, RoomPlan room, RoomLevel level, RNG rng) {
        int total = 0;
        for (int index = 0; index < kinds.size(); index++) {
            total += isLeft(kinds.get(index), used[index], room, level) ? kinds.get(index).weight() : 0;
        }
        if (total == 0) {
            return;
        }
        int roll = rng.i(total);
        for (int index = 0; index < kinds.size(); index++) {
            if (isLeft(kinds.get(index), used[index], room, level)) {
                roll -= kinds.get(index).weight();
                if (roll < 0) {
                    room.use(kinds.get(index));
                    used[index]++;
                    return;
                }
            }
        }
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
        for (WallRun run : ground.runs()) {
            for (int position = run.first(); position <= run.last(); position++) {
                int insideX = run.insideX(position);
                int insideZ = run.insideZ(position);
                int room = ground.roomAt(insideX, insideZ);
                if (room < 0 || !outline.main().contains(run.x(position), run.z(position)) && !outline.joints().isEmpty() || ground.rooms().get(room).kind() == null || !ground.rooms().get(room).kind().hearth()
                        || !ground.isFree(insideX, insideZ) || run.out() == BlockFace.SOUTH
                        || !sizes.plot().contains(run.outsideX(position), 0, run.outsideZ(position))
                        || outline.facesCourt(run.outsideX(position), run.outsideZ(position)) || !carriesOn(storeys, run, position)
                        || isChimneyInTheWay(wayIn, run, position)) {
                    continue;
                }
                double score = rng.nextDouble() * 2 + (run.out() == BlockFace.NORTH ? 0 : 1.5)
                        - Math.abs(position - (run.length() - 1) / 2D) * 0.4 - (ground.isOpening(run.x(position), run.z(position)) ? 0.5 : 0);
                if (score > bestScore) {
                    bestScore = score;
                    best = new BuildingPlan.Hearth(run, position);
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

    /** Whether the chimney, three blocks wide at its foot, would stand before the front door or crowd it. */
    private static boolean isChimneyInTheWay(WayIn wayIn, WallRun run, int position) {
        for (int foot = position - 1; foot <= position + 1; foot++) {
            if (wayIn.isBefore(run.outsideX(foot), run.outsideZ(foot), wayIn.dressed() + BESIDE_DOOR)) {
                return true;
            }
        }
        return false;
    }

    private static boolean carriesOn(List<StoreyPlan> storeys, WallRun run, int position) {
        for (StoreyPlan storey : storeys) {
            int value = storey.shell().get(run.x(position), run.z(position));
            if (value == StoreyPlan.INSIDE || value == StoreyPlan.WALL && storey.shell().get(run.outsideX(position), run.outsideZ(position)) != StoreyPlan.OPEN_AIR) {
                return false;
            }
        }
        return true;
    }

    /** Closes the windows beside the chimney, and those in other walls that it would stand before. */
    private static void closeWindowsAt(StoreyPlan storey, BuildingPlan.Hearth hearth) {
        WallRun wall = hearth.run();
        int chimney = hearth.position();
        // The chimney is three blocks wide at its foot and one above.
        int foot = storey.level() == 0 ? 1 : 0;
        for (WallOpening opening : List.copyOf(storey.openings())) {
            for (int position = opening.start(); !opening.isDoor() && position <= opening.end(); position++) {
                WallRun run = opening.run();
                boolean beside = run.out() == wall.out() && Math.abs(run.x(position) - wall.x(chimney)) + Math.abs(run.z(position) - wall.z(chimney)) <= 1;
                boolean behind = false;
                for (int side = chimney - foot; side <= chimney + foot; side++) {
                    behind |= run.outsideX(position) == wall.outsideX(side) && run.outsideZ(position) == wall.outsideZ(side)
                            || run.insideX(position) == wall.x(side) && run.insideZ(position) == wall.z(side);
                }
                if (beside || behind) {
                    storey.close(opening);
                    break;
                }
            }
        }
    }
}
