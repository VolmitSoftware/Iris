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
import java.util.List;
import java.util.stream.IntStream;

/** Finds the places for bay windows on a planned building, and closes the windows they stand before. */
final class OrielSearch {
    private static final int[] WIDTHS = {5, 4, 3};
    /** How thick a wall that moves may get behind one. */
    private static final int THICKEST_WALL = 3;
    /** Rows a front door takes with the lights or the hood over it. */
    private static final int DOOR_ROWS = 3;
    /** Blocks beside a balcony's door its floor and eaves may take. */
    private static final int BESIDE_BALCONY = 4;
    /** How far the front of one floor may be from that of the floor below. */
    private static final int FARTHEST_APART = 4;
    private static final int HIGHEST_START = 2;

    private final BuildingPlan plan;
    private final BuildingStyle style;
    private final List<StoreyPlan> storeys;
    private final WayIn wayIn;
    private final RNG rng;

    OrielSearch(BuildingPlan plan, BuildingStyle style, RNG rng) {
        this.plan = plan;
        this.style = style;
        this.storeys = plan.storeys();
        this.wayIn = WayIn.to(plan.door(), plan.sizes());
        this.rng = rng;
    }

    /** One column of them, or two on different stretches of wall. */
    List<Oriel> find() {
        List<Oriel> found = new ArrayList<>();
        int most = storeys.size() > 1 && rng.nextBoolean() ? 2 : 1;
        for (int count = 0; count < most; count++) {
            List<Oriel.Box> best = best(found);
            if (best.isEmpty()) {
                break;
            }
            best.forEach(this::takeWindows);
            found.add(new Oriel(best, isUnderRoof(best.getLast())));
        }
        return List.copyOf(found);
    }

    private List<Oriel.Box> best(List<Oriel> others) {
        boolean onGround = storeys.size() == 1 || rng.nextBoolean();
        int floors = rng.i(3) > 0 ? storeys.size() : 1 + rng.i(storeys.size());
        List<Oriel.Box> best = List.of();
        double bestScore = Double.NEGATIVE_INFINITY;
        for (StoreyPlan storey : storeys.subList(0, Math.min(storeys.size(), HIGHEST_START + 1))) {
            for (WallRun run : storey.runs()) {
                for (int width : WIDTHS) {
                    for (int start = first(run); start + width - 1 <= last(run); start++) {
                        List<Oriel.Box> boxes = column(boxAt(storey, run, start, width, 1, others), floors, 1, others);
                        double score = boxes.isEmpty() ? Double.NEGATIVE_INFINITY : score(boxes, onGround);
                        if (score > bestScore) {
                            bestScore = score;
                            best = boxes;
                        }
                    }
                }
            }
        }
        if (!best.isEmpty() && best.getFirst().end() - best.getFirst().start() >= 3 && rng.i(3) > 0) {
            Oriel.Box first = best.getFirst();
            List<Oriel.Box> deeper = column(boxAt(first.storey(), first.run(), first.start(), first.end() - first.start() + 1, 2, others), best.size(), 2, others);
            best = deeper.size() == best.size() && deeper.stream().allMatch(this::hasRoomForEaves) ? deeper : best;
        }
        return best;
    }

    /** Where a box may start. The faces of a tower meet at blunt corners, so one may take up a whole face. */
    private int first(WallRun run) {
        return plan.outline().main().isSquare() ? run.first() : 0;
    }

    private int last(WallRun run) {
        return plan.outline().main().isSquare() ? run.last() : run.length() - 1;
    }

    private double score(List<Oriel.Box> boxes, boolean onGround) {
        Oriel.Box first = boxes.getFirst();
        WallRun run = first.run();
        int level = first.storey().level();
        double side = run.out() == BlockFace.SOUTH ? 2 : run.out() == BlockFace.NORTH ? 0 : 1;
        boolean atCorner = plan.outline().main().isSquare() && (first.start() == run.first() || first.end() == run.last());
        return 1.2 * Math.min(3, boxes.size()) + side + (onGround == (level == 0) ? 2 : 0) - Math.max(0, level - 1) * 0.7 + (first.end() - first.start()) * 0.3
                - (atCorner ? 0.8 : 0) + rng.nextDouble() * 1.5;
    }

    /** The box and those over it on the next floors, as many as there is room for. */
    private List<Oriel.Box> column(Oriel.Box first, int floors, int depth, List<Oriel> others) {
        List<Oriel.Box> boxes = new ArrayList<>();
        for (Oriel.Box box = first; box != null; box = boxes.size() < floors ? over(box, depth, others) : null) {
            boxes.add(box);
        }
        while (!boxes.isEmpty() && runsIntoEaves(boxes.getLast())) {
            boxes.removeLast();
        }
        return boxes;
    }

    /** The box over another one, moved along with a wall that leans; null where it has no room. */
    private Oriel.Box over(Oriel.Box below, int depth, List<Oriel> others) {
        int level = below.storey().level() + 1;
        if (level >= storeys.size()) {
            return null;
        }
        WallRun from = below.run();
        int height = plan.sizes().storeyHeight();
        LayerShift here = plan.sizes().curve().at(level * height - height / 2);
        LayerShift next = plan.sizes().curve().at(level * height + height - height / 2);
        int x = from.x(below.start()) + from.along().stepX() * (next.east() - here.east());
        int z = from.z(below.start()) + from.along().stepZ() * (next.south() - here.south());
        for (WallRun run : storeys.get(level).runs()) {
            int away = Math.abs(run.beyond(from));
            for (int aside = 0; run.out() == from.out() && away <= FARTHEST_APART && aside < 3; aside++) {
                int start = (x - run.startX()) * run.along().stepX() + (z - run.startZ()) * run.along().stepZ() + (aside == 2 ? -1 : aside);
                Oriel.Box box = start < first(run) ? null : boxAt(storeys.get(level), run, start, below.end() - below.start() + 1, depth, others);
                if (box != null) {
                    return box.carriedBy(Math.max(1, Math.min(height - 2, box.run().beyond(from) + box.out() - below.out())));
                }
            }
        }
        return null;
    }

    /** A box on one floor; null where it has no room. */
    private Oriel.Box boxAt(StoreyPlan storey, WallRun run, int start, int width, int depth, List<Oriel> others) {
        int end = start + width - 1;
        if (end > last(run) || plan.hasGallery(storey.level()) || plan.hasGallery(storey.level() + 1) || !hasRoomBehind(storey, run, start, end)) {
            return null;
        }
        int wall = plan.layers() == null ? 0 : IntStream.rangeClosed(start, end).flatMap(position -> IntStream.rangeClosed(storey.floorY(), storey.ceilingY())
                .map(y -> plan.layers().beyond(run, position, y))).max().orElse(0);
        Oriel.Box box = new Oriel.Box(storey, run, start, end, wall, wall + depth, 0);
        if (wall > THICKEST_WALL || !isInTheOpen(box) || isBesideDoor(box) || isBesideChimney(box) || others.stream().flatMap(other -> other.boxes().stream()).anyMatch(other -> isBeside(box, other))) {
            return null;
        }
        int under = storey.level() == 0 ? 0 : rowsBelow(box, (width + 1) / 2);
        return under < 0 ? null : box.carriedBy(under);
    }

    /** Whether one room lies behind all of it, with floor to stand on. */
    private static boolean hasRoomBehind(StoreyPlan storey, WallRun run, int start, int end) {
        int room = storey.roomAt(run.insideX(start + 1), run.insideZ(start + 1));
        for (int position = start + 1; position < end; position++) {
            int x = run.insideX(position);
            int z = run.insideZ(position);
            if (room < 0 || storey.roomAt(x, z) != room || storey.isHole(x, z) || storey.isStairs(x, z)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the box and the blocks beside it are within the plot and touch no other wall or lower roof. */
    private boolean isInTheOpen(Oriel.Box box) {
        StoreyPlan storey = box.storey();
        for (int position = box.start() - 1; position <= box.end() + 1; position++) {
            for (int out = box.wall() + 1; out <= box.out(); out++) {
                int x = box.x(position, out);
                int z = box.z(position, out);
                if (!plan.sizes().plot().contains(x, 0, z) || storey.shell().get(x, z) != StoreyPlan.OPEN_AIR || isOverLowerWing(storey.level(), x, z)) {
                    return false;
                }
                for (int y = storey.floorY(); plan.layers() != null && y <= storey.ceilingY(); y++) {
                    if (plan.layers().covers(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return storey.openings().stream().map(plan::outside).noneMatch(opening -> opening.run().out() != box.run().out() && isBefore(opening, box, 0));
    }

    private boolean isOverLowerWing(int level, int x, int z) {
        for (int below = 0; below < level; below++) {
            int floors = below + 1;
            if (plan.wingsUnderRoof(below).stream().anyMatch(wing -> wing.storeys() == floors && wing.contains(x, z))) {
                return true;
            }
        }
        return false;
    }

    private boolean isBesideDoor(Oriel.Box box) {
        int level = box.storey().level();
        boolean roofed = plan.sizes().porch() == BuildingPorch.PORCH;
        if (level == 0 || roofed && box.storey().floorY() <= plan.ground().floorY() + 2 * DOOR_ROWS) {
            for (int position = box.start(); position <= box.end(); position++) {
                if (wayIn.isBefore(box.x(position, box.out()), box.z(position, box.out()), wayIn.dressed() + 1)) {
                    return true;
                }
            }
        }
        for (StoreyPlan storey : storeys.subList(Math.max(0, level - 1), Math.min(storeys.size(), level + 2))) {
            for (WallOpening opening : storey.openings()) {
                if (opening.kind() == WallOpening.Kind.SIDE_DOOR && isBefore(plan.outside(opening), box, BESIDE_BALCONY)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isBefore(WallOpening opening, Oriel.Box box, int around) {
        return IntStream.rangeClosed(opening.start(), opening.end()).anyMatch(position -> box.covers(opening.run().outsideX(position), opening.run().outsideZ(position), around));
    }

    private static boolean isUnder(WallOpening opening, Oriel.Box box) {
        return IntStream.rangeClosed(opening.start(), opening.end()).anyMatch(position -> box.isOver(opening.run().outsideX(position), opening.run().outsideZ(position)));
    }

    private boolean isBesideChimney(Oriel.Box box) {
        if (plan.hearth() == null) {
            return false;
        }
        int around = box.storey().level() == 0 ? 2 : 1;
        return IntStream.rangeClosed(box.storey().floorY() - 2, box.storey().ceilingY() + 1).boxed().flatMap(y -> plan.hearth().columns(y - plan.ground().floorY()).stream())
                .anyMatch(column -> box.covers(column.x(), column.z(), around));
    }

    private static boolean isBeside(Oriel.Box box, Oriel.Box other) {
        for (int position = other.start(); position <= other.end(); position++) {
            for (int out = other.wall(); out <= other.out(); out++) {
                if (box.covers(other.x(position, out), other.z(position, out), 2)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** How many of the wanted rows under a box are free of the windows and the door below; negative when a door needs them all. */
    private int rowsBelow(Oriel.Box box, int wanted) {
        StoreyPlan below = storeys.get(box.storey().level() - 1);
        int rows = Math.min(wanted, below.height() - 2);
        for (WallOpening opening : below.openings()) {
            WallOpening outside = plan.outside(opening);
            if (opening.isDoor() && isBefore(outside, box, 1)) {
                rows = Math.min(rows, below.height() - 1 - Math.max(DOOR_ROWS, opening.height() + 1));
                if (rows < 1) {
                    return -1;
                }
            }
        }
        for (WallOpening opening : below.openings()) {
            if (!opening.isDoor() && isUnder(plan.outside(opening), box)) {
                rows = Math.min(rows, Math.max(1, below.ceilingY() - opening.bottom() - opening.height()));
            }
        }
        return rows;
    }

    /** Whether eaves hang down over the box, and no roof of its own can lead it out of them. */
    private boolean runsIntoEaves(Oriel.Box top) {
        int middle = (top.start() + top.end()) / 2;
        BuildingWing wing = plan.wingsAt(top.storey().level()).stream().filter(under -> !under.isAddition() && under.contains(top.run().x(middle), top.run().z(middle))).findFirst().orElse(null);
        if (wing == null || !wing.isSquare() || wing.storeys() != top.storey().level() + 1) {
            return false;
        }
        RoofStyle roof = style.roofOf(wing, plan.outline());
        boolean ends = (roof.shape() == RoofShape.GABLE || roof.shape() == RoofShape.GAMBREL) && wing.ridgeEastWest() != (top.run().along() == BlockFace.EAST);
        return roof.shape() != RoofShape.FLAT && !ends && !isUnderRoof(top);
    }

    private boolean isUnderRoof(Oriel.Box top) {
        WallRun run = top.run();
        int middle = (top.start() + top.end()) / 2;
        RoofShape shape = style.roof().shape();
        boolean everySide = shape == RoofShape.HIP || shape == RoofShape.MANSARD;
        return plan.wingsAt(top.storey().level()).stream().filter(wing -> wing.contains(run.x(middle), run.z(middle)) && !wing.isAddition()).findFirst()
                .filter(wing -> wing.isSquare() && wing.storeys() == top.storey().level() + 1 && wing.storeys() == plan.outline().main().storeys())
                .filter(wing -> everySide || (shape == RoofShape.GABLE || shape == RoofShape.GAMBREL) && wing.ridgeEastWest() == (run.along() == BlockFace.EAST))
                .isPresent() && hasRoomForEaves(top);
    }

    private boolean hasRoomForEaves(Oriel.Box box) {
        return plan.sizes().plot().contains(box.x(box.start(), box.out() + 1), 0, box.z(box.start(), box.out() + 1));
    }

    /** Closes what the box stands before or beside, and opens the wall to it. */
    private void takeWindows(Oriel.Box box) {
        StoreyPlan storey = box.storey();
        for (WallOpening opening : List.copyOf(storey.openings())) {
            if (opening.kind() == WallOpening.Kind.WINDOW && opening.run().equals(box.run()) && opening.end() >= box.start() - 1 && opening.start() <= box.end() + 1) {
                storey.close(opening);
            }
        }
        if (storey.level() > 0) {
            StoreyPlan below = storeys.get(storey.level() - 1);
            for (WallOpening opening : List.copyOf(below.openings())) {
                if (opening.kind() == WallOpening.Kind.WINDOW && opening.bottom() + opening.height() > storey.floorY() - box.under() && isUnder(plan.outside(opening), box)) {
                    below.close(opening);
                }
            }
        }
        storey.open(box.opening());
        int middle = (box.start() + box.end()) / 2;
        storey.keepClear(box.run().insideX(middle), box.run().insideZ(middle));
    }
}
