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

package art.arcane.iris.probe;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.structure.object.IrisObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Finds where the rooms of a finished building are open to the outside although nothing there is meant to be. A room is what
 * the walls enclose layer by layer; the fewest faces that would have to be closed to part all rooms from the outside are the
 * openings. Doorways, windows, balconies, hatches over a ladder, chimneys and the notches of stairs that hold up a beam or
 * round a window off are meant to be open, everything else is a hole.
 */
public final class BuildingHoles {
    private static final BlockFace[] SIDES = BlockFace.values();
    /** Gaps in a wall up to this many half blocks do not open a layer. */
    private static final int WALL_GAP = 4;
    /** Doorways, windows and balconies are at least this many half blocks high. */
    private static final int DOORWAY = 4;
    /** How far around a cell a doorway may go on, in half blocks. */
    private static final int BESIDE = 5;
    /** Chimneys go on for at least this many half blocks. */
    private static final int FLUE = 4;
    /** A room has space for a cube of this many half blocks. */
    private static final int ROOM = 4;
    /** Stairs start at most this many blocks below the opening they lead through. */
    private static final int FLIGHT = 2;
    /** The share of a room that has a floor below it and a roof above. */
    private static final double ENCLOSED = 0.7;
    private static final double LEADS_OUT = 0.4;

    /**
     * An opening that is not meant.
     *
     * @param toward  from the room to the outside
     * @param lowest  the block of the room at its lowest corner, from where the building starts
     * @param highest the one at the opposite corner
     * @param faces   how many quarters of a block's side are open
     */
    public record Hole(BlockFace toward, IrisBlockVector lowest, IrisBlockVector highest, int faces) {
        @Override
        public String toString() {
            return "open %s at right %d, up %d, out %d to %d, %d, %d (%d quarters)".formatted(toward.key(), lowest.getBlockX(), lowest.getBlockY(), lowest.getBlockZ(),
                    highest.getBlockX(), highest.getBlockY(), highest.getBlockZ(), faces);
        }
    }

    private final HalfBlockGrid grid;
    private final boolean roofed;
    private final int[] steps;
    private final boolean[] rooms;
    /** For every side of every cell 1 when a way to the outside leads through it, and -1 when one comes in by it. */
    private final byte[] ways;
    /** How many cells away from the rooms; -1 where no way is left. */
    private final int[] distances;

    private BuildingHoles(HalfBlockGrid grid, boolean roofed) {
        this.grid = grid;
        this.roofed = roofed;
        steps = Arrays.stream(SIDES).mapToInt(grid::step).toArray();
        rooms = new boolean[grid.size()];
        ways = new byte[grid.size() * SIDES.length];
        distances = new int[grid.size()];
    }

    /** The holes of a building, measured from where it starts: those of its rooms, and those in the floors of what lies open to the sky. */
    public static List<Hole> in(IrisObject building) {
        HalfBlockGrid grid = new HalfBlockGrid(building);
        Set<Hole> holes = new LinkedHashSet<>(new BuildingHoles(grid, true).find());
        new BuildingHoles(grid, false).find().stream().filter(hole -> hole.toward() == BlockFace.DOWN).forEach(holes::add);
        return List.copyOf(holes);
    }

    /** One line per hole in the variants of a recipe while they are new; aging makes holes on purpose. */
    public static List<String> warnings(ProceduralVariants recipe) {
        List<String> warnings = new ArrayList<>();
        for (int index = 0; index < recipe.variantCount(); index++) {
            String key = recipe.variantKey(index);
            recipe.variant(index, new ProceduralInputs(Map.of(), null, OptionalDouble.of(0))).ifPresent(building -> in(building).forEach(hole -> warnings.add(key + " is " + hole)));
        }
        return warnings;
    }

    private List<Hole> find() {
        findRooms();
        while (reachOutside()) {
            takeWays();
        }
        List<Hole> holes = new ArrayList<>();
        boolean[] seen = new boolean[grid.size()];
        for (int cell = 0; cell < seen.length; cell++) {
            if (isInside(cell) && !seen[cell]) {
                List<Integer> room = connected(cell, seen);
                if (isEnclosed(room)) {
                    holes.addAll(holes(room));
                }
            }
        }
        return holes;
    }

    /** Marks what the walls enclose in every half layer above the ground, but for what has no roof or no floor. */
    private void findRooms() {
        int layer = grid.width() * grid.depth();
        boolean[] gaps = new boolean[grid.size()];
        int lowest = grid.height();
        for (int halfY = grid.height() - 2; halfY > 0 && grid.isOpen(grid.cell(0, halfY, 0)); halfY--) {
            for (int halfZ = 0; halfZ < grid.depth(); halfZ++) {
                closeGaps(gaps, grid.cell(0, halfY, halfZ), 1, grid.width());
            }
            for (int halfX = 0; halfX < grid.width(); halfX++) {
                closeGaps(gaps, grid.cell(halfX, halfY, 0), grid.width(), grid.depth());
            }
            markParts(halfY, roofed ? layer : 0, gaps, cell -> true);
            lowest = halfY;
        }
        for (int halfY = lowest; halfY < grid.height() - 1; halfY++) {
            boolean[] closedAbove = Arrays.copyOfRange(rooms, halfY * layer, (halfY + 1) * layer);
            Arrays.fill(rooms, halfY * layer, (halfY + 1) * layer, false);
            markParts(halfY, -layer, gaps, cell -> closedAbove[cell % layer]);
        }
    }

    /** Marks the parts of a layer that are as wide as a room and closed toward {@code beyond}, or go on there in a room, more than not; all of them without one. */
    private void markParts(int halfY, int beyond, boolean[] gaps, IntPredicate among) {
        int layer = grid.width() * grid.depth();
        int first = halfY * layer;
        boolean[] seen = new boolean[layer];
        layerPart(first, first, seen, gaps);
        for (int cell = first; cell < first + layer; cell++) {
            if (grid.isOpen(cell) && !gaps[cell] && !seen[cell - first] && among.test(cell)) {
                List<Integer> part = layerPart(cell, first, seen, gaps);
                if (part.size() >= ROOM * ROOM && (beyond == 0 || isClosed(part, beyond, gaps))) {
                    part.forEach(inside -> rooms[inside] = true);
                }
            }
        }
    }

    /** Whether most of what lies beyond the part is closed or in a room. Gaps tell nothing, they may be a doorway as well as a narrow room. */
    private boolean isClosed(List<Integer> part, int beyond, boolean[] gaps) {
        List<Integer> next = part.stream().map(inside -> inside + beyond).filter(cell -> !grid.isOpen(cell) || !gaps[cell]).toList();
        return next.stream().filter(cell -> grid.isOpen(cell) && !rooms[cell]).count() < LEADS_OUT * next.size();
    }

    private void closeGaps(boolean[] gaps, int start, int step, int length) {
        int last = -1;
        for (int at = 0; at < length; at++) {
            if (!grid.isOpen(start + at * step)) {
                for (int gap = last + 1; last >= 0 && at - last - 1 <= WALL_GAP && gap < at; gap++) {
                    gaps[start + gap * step] = true;
                }
                last = at;
            }
        }
    }

    private List<Integer> layerPart(int start, int first, boolean[] seen, boolean[] gaps) {
        List<Integer> part = new ArrayList<>(List.of(start));
        seen[start - first] = true;
        for (int next = 0; next < part.size(); next++) {
            int cell = part.get(next);
            for (int side = 0; side < SIDES.length; side++) {
                int beside = cell + steps[side];
                boolean leaves = SIDES[side].isVertical() || SIDES[side].stepX() < 0 && grid.halfX(cell) == 0 || SIDES[side].stepX() > 0 && grid.halfX(cell) == grid.width() - 1
                        || SIDES[side].stepZ() < 0 && grid.halfZ(cell) == 0 || SIDES[side].stepZ() > 0 && grid.halfZ(cell) == grid.depth() - 1;
                if (!leaves && !seen[beside - first] && grid.isOpen(beside) && !gaps[beside]) {
                    seen[beside - first] = true;
                    part.add(beside);
                }
            }
        }
        return part;
    }

    /** Measures how far everything is from the rooms along the ways that are left; whether one still leads outside. */
    private boolean reachOutside() {
        Arrays.fill(distances, -1);
        int[] queue = new int[grid.size()];
        int end = 0;
        for (int cell = 0; cell < rooms.length; cell++) {
            if (rooms[cell]) {
                distances[cell] = 0;
                queue[end++] = cell;
            }
        }
        boolean reached = false;
        for (int next = 0; next < end; next++) {
            int cell = queue[next];
            if (grid.isBorder(cell)) {
                reached = true;
                continue;
            }
            for (int side = 0; side < SIDES.length; side++) {
                int beside = cell + steps[side];
                if (distances[beside] < 0 && isPassable(cell, side)) {
                    distances[beside] = distances[cell] + 1;
                    queue[end++] = beside;
                }
            }
        }
        return reached;
    }

    private boolean isPassable(int cell, int side) {
        return grid.isOpen(cell + steps[side]) && ways[cell * SIDES.length + side] < 1;
    }

    /** Takes ways straight to the outside until none of that length is left, each face only once. */
    private void takeWays() {
        byte[] tried = new byte[grid.size()];
        int[] way = new int[grid.size()];
        for (int room = 0; room < rooms.length; room++) {
            while (rooms[room] && takeWay(room, tried, way)) {
                // Every way out of the cell.
            }
        }
    }

    private boolean takeWay(int start, byte[] tried, int[] way) {
        int length = 0;
        int cell = start;
        while (!grid.isBorder(cell)) {
            while (tried[cell] < SIDES.length && !(isPassable(cell, tried[cell]) && distances[cell + steps[tried[cell]]] == distances[cell] + 1)) {
                tried[cell]++;
            }
            if (tried[cell] < SIDES.length) {
                way[length++] = cell * SIDES.length + tried[cell];
                cell += steps[tried[cell]];
            } else if (length == 0) {
                return false;
            } else {
                distances[cell] = -2;
                cell = way[--length] / SIDES.length;
                tried[cell]++;
            }
        }
        for (int index = 0; index < length; index++) {
            int side = way[index] % SIDES.length;
            ways[way[index]]++;
            ways[(way[index] / SIDES.length + steps[side]) * SIDES.length + SIDES[side].opposite().ordinal()]--;
        }
        return length > 0;
    }

    /** Whether the cell is still reached from the rooms after all ways out are taken. */
    private boolean isInside(int cell) {
        return distances[cell] >= 0 && !grid.isBorder(cell);
    }

    private List<Integer> connected(int start, boolean[] seen) {
        List<Integer> cells = new ArrayList<>(List.of(start));
        seen[start] = true;
        for (int next = 0; next < cells.size(); next++) {
            for (int step : steps) {
                int beside = cells.get(next) + step;
                if (isInside(beside) && !seen[beside]) {
                    seen[beside] = true;
                    cells.add(beside);
                }
            }
        }
        return cells;
    }

    /** Whether it has a floor and a roof, unlike the space under an eave or an awning. */
    private boolean isEnclosed(List<Integer> room) {
        return room.stream().anyMatch(this::hasSpace) && closedShare(room, BlockFace.DOWN) >= ENCLOSED && (!roofed || closedShare(room, BlockFace.UP) >= ENCLOSED);
    }

    private boolean hasSpace(int corner) {
        for (int at = 0; at < ROOM * ROOM * ROOM; at++) {
            int cell = corner + grid.cell(at % ROOM, at / (ROOM * ROOM), at / ROOM % ROOM);
            if (cell >= grid.size() || !isInside(cell)) {
                return false;
            }
        }
        return true;
    }

    private double closedShare(List<Integer> room, BlockFace side) {
        int step = grid.step(side);
        List<Integer> ends = room.stream().filter(cell -> !isInside(cell + step)).toList();
        return ends.stream().filter(cell -> !grid.isOpen(cell + step)).count() / (double) ends.size();
    }

    private List<Hole> holes(List<Integer> room) {
        Map<BlockFace, Set<Integer>> bySide = new EnumMap<>(BlockFace.class);
        Set<Integer> open = new HashSet<>();
        for (BlockFace side : SIDES) {
            int step = grid.step(side);
            bySide.put(side, room.stream().filter(cell -> grid.isOpen(cell + step) && !isInside(cell + step)).collect(Collectors.toSet()));
            open.addAll(bySide.get(side));
        }
        List<Hole> holes = new ArrayList<>();
        while (!open.isEmpty()) {
            List<Integer> opening = takeOpening(open);
            if (opening.stream().anyMatch(cell -> isInDoorway(cell, bySide))) {
                continue;
            }
            for (BlockFace side : SIDES) {
                Set<Integer> facing = opening.stream().filter(bySide.get(side)::contains).collect(Collectors.toSet());
                while (!facing.isEmpty()) {
                    List<Integer> part = takeOpening(facing);
                    if (!isMeant(part, side)) {
                        holes.add(hole(part, side));
                    }
                }
            }
        }
        return holes;
    }

    /** Whether the opening leads sideways here for the height of a doorway, also around what stands in front of it and past a table top in it. */
    private boolean isInDoorway(int cell, Map<BlockFace, Set<Integer>> bySide) {
        boolean[] open = new boolean[2 * DOORWAY - 1];
        for (int row = 0; row < open.length; row++) {
            open[row] = leadsOut(cell, row - DOORWAY + 1, bySide);
        }
        return IntStream.range(0, DOORWAY).anyMatch(low -> open[low] && open[low + DOORWAY - 1] && IntStream.range(1, DOORWAY - 1).filter(row -> !open[low + row]).count() <= 1);
    }

    private boolean leadsOut(int cell, int rise, Map<BlockFace, Set<Integer>> bySide) {
        for (int beside = 0; beside < BESIDE * BESIDE; beside++) {
            int near = cell + grid.cell(beside % BESIDE - BESIDE / 2, rise, beside / BESIDE - BESIDE / 2);
            if (Arrays.stream(SIDES).anyMatch(side -> !side.isVertical() && bySide.get(side).contains(near))) {
                return true;
            }
        }
        return false;
    }

    /** Takes one cell and all that lie next to each other with it, also at a corner. */
    private List<Integer> takeOpening(Set<Integer> open) {
        int start = open.iterator().next();
        open.remove(start);
        List<Integer> opening = new ArrayList<>(List.of(start));
        for (int next = 0; next < opening.size(); next++) {
            for (int beside = 0; beside < 27; beside++) {
                int cell = opening.get(next) + grid.cell(beside % 3 - 1, beside / 9 - 1, beside / 3 % 3 - 1);
                if (open.remove(cell)) {
                    opening.add(cell);
                }
            }
        }
        return opening;
    }

    private boolean isMeant(List<Integer> opening, BlockFace side) {
        int out = grid.step(side);
        if (side.isVertical()) {
            return opening.stream().anyMatch(cell -> isBesideLadder(cell - 2 * out) || isBesideLadder(cell) || isBesideLadder(cell + 2 * out) || isOverFlight(cell))
                    || side == BlockFace.UP && isFlue(opening);
        }
        int below = 2 * grid.step(BlockFace.DOWN);
        return opening.stream().allMatch(cell -> isOverStep(cell + below, out) || isOverShelf(cell + below, out) || isStepUp(cell + out)
                || grid.isFlight(cell + below, out) && grid.isFlight(cell + out, out))
                || opening.stream().anyMatch(cell -> grid.isRailing(cell + below) || grid.isRailing(cell + out + below))
                || opening.stream().allMatch(cell -> grid.isRounding(cell) || grid.isRounding(cell + out));
    }

    /** Whether a doorway goes on below here behind a slab or stairs that lead up to it. */
    private boolean isOverStep(int cell, int out) {
        return grid.isEmpty(cell) && !grid.isFull(cell + out) && !grid.isEmpty(cell + out);
    }

    /** Whether a window goes on below here behind a shelf. */
    private boolean isOverShelf(int cell, int out) {
        return grid.isShelf(cell) && grid.isEmpty(cell + out);
    }

    /** Whether a flight made of slabs goes on up here, with nothing over it. */
    private boolean isStepUp(int cell) {
        return grid.isSlabStep(cell) && IntStream.range(0, DOORWAY).allMatch(rise -> grid.isOpen(cell + rise * grid.step(BlockFace.UP)));
    }

    private boolean isBesideLadder(int cell) {
        return Arrays.stream(SIDES).filter(side -> !side.isVertical()).anyMatch(side -> grid.isClimbed(cell) || grid.isClimbed(cell + 2 * grid.step(side)));
    }

    private boolean isOverFlight(int cell) {
        for (int below = 0; below <= FLIGHT; below++) {
            int step = cell + 2 * below * grid.step(BlockFace.DOWN);
            if (step >= 0 && (grid.isStairs(step) || grid.isSlabStep(step))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the opening goes on upward as a shaft. */
    private boolean isFlue(List<Integer> opening) {
        Set<Integer> columns = new HashSet<>(opening);
        int up = grid.step(BlockFace.UP);
        for (int cell : opening) {
            for (int rise = 1; rise <= FLUE; rise++) {
                int inside = cell + rise * up;
                if (inside + up >= grid.size() || !grid.isOpen(inside)) {
                    return false;
                }
                for (BlockFace side : SIDES) {
                    if (!side.isVertical() && !columns.contains(cell + grid.step(side)) && grid.isOpen(inside + grid.step(side))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private Hole hole(List<Integer> opening, BlockFace side) {
        int[] lowest = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] highest = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int cell : opening) {
            IrisBlockVector block = grid.block(cell);
            int[] at = {block.getBlockX(), block.getBlockY(), block.getBlockZ()};
            for (int axis = 0; axis < at.length; axis++) {
                lowest[axis] = Math.min(lowest[axis], at[axis]);
                highest[axis] = Math.max(highest[axis], at[axis]);
            }
        }
        return new Hole(side, new IrisBlockVector(lowest[0], lowest[1], lowest[2]), new IrisBlockVector(highest[0], highest[1], highest[2]), opening.size());
    }
}
