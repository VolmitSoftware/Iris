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
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * An object in half blocks, with some room around it: stairs and slabs as they are cut, and everything thin that closes an
 * opening, such as doors, glass panes, bars and railings, as a whole block. Under the ground everything is closed but what
 * the object clears.
 */
final class HalfBlockGrid {
    private static final int ROOM = 2;
    private static final int WHOLE = 255;
    private static final int LOWER_HALF = 0x0F;
    private static final String STAIRS = "_stairs";
    private static final String SLAB = "_slab";
    private static final String SHELF = "_shelf";
    private static final String TRAPDOOR = "_trapdoor";
    private static final List<String> CLOSES = List.of("_door", TRAPDOOR, "_fence_gate", "_pane", "_bars", "_fence", "_wall", "_leaves", "glass",
            "farmland", "dirt_path", SHELF, "barrel", "beehive", "bee_nest", "slime_block", "honey_block", "ice", "sea_lantern", "glowstone", "_bulb",
            "_grate", "jack_o_lantern", "scaffolding", "hay_block", "mushroom_block", "mushroom_stem", "mangrove_roots", "_log", "_wood", "tnt",
            "spawner", "bookshelf", "furnace", "smoker", "piston", "observer", "crafter", "_golem_statue", "campfire");
    private static final List<String> RAILINGS = List.of("_fence", "_fence_gate", "_wall", "_bars", TRAPDOOR, "_pane", "_leaves");
    private static final List<String> WINDOWS = List.of("glass", "_pane", "_bars", "_door");
    private static final List<String> CLIMBED = List.of("ladder", "scaffolding");

    private final int width;
    private final int height;
    private final int depth;
    private final int minX;
    private final int minY;
    private final int minZ;
    private final boolean[] closed;
    private final Set<Integer> railings = new HashSet<>();
    private final Set<Integer> climbed = new HashSet<>();
    private final Set<Integer> stairs = new HashSet<>();
    /** The half layer every single slab fills. */
    private final Map<Integer, Integer> slabs = new HashMap<>();
    private final Set<Integer> braces = new HashSet<>();
    private final Set<Integer> windows = new HashSet<>();
    private final Set<Integer> shelves = new HashSet<>();
    private final Set<Integer> flatTrapdoors = new HashSet<>();

    HalfBlockGrid(IrisObject object) {
        ObjectDetails details = object.getDetails();
        IrisBlockVector origin = details == null || details.origin() == null ? new IrisBlockVector(0, 0, 0) : details.origin();
        int[] from = new int[3];
        int[] to = new int[3];
        object.getBlocks().forEach((position, state) -> {
            int[] at = {position.getBlockX() - origin.getBlockX(), position.getBlockY() - origin.getBlockY(), position.getBlockZ() - origin.getBlockZ()};
            for (int axis = 0; axis < at.length; axis++) {
                from[axis] = Math.min(from[axis], at[axis]);
                to[axis] = Math.max(to[axis], at[axis]);
            }
        });
        minX = from[0] - ROOM;
        minY = from[1] - ROOM;
        minZ = from[2] - ROOM;
        width = 2 * (to[0] - minX + ROOM + 1);
        height = 2 * (to[1] - minY + ROOM + 1);
        depth = 2 * (to[2] - minZ + ROOM + 1);
        closed = new boolean[width * height * depth];
        for (int cell = 0; cell < -2 * minY * width * depth; cell++) {
            closed[cell] = true;
        }
        if (details != null) {
            details.cleared().forEach(position -> set(position.getBlockX() - origin.getBlockX(), position.getBlockY() - origin.getBlockY(), position.getBlockZ() - origin.getBlockZ(), 0));
        }
        object.getBlocks().forEach((position, state) -> add(position.getBlockX() - origin.getBlockX(), position.getBlockY() - origin.getBlockY(), position.getBlockZ() - origin.getBlockZ(), state));
        flatTrapdoors.stream().filter(trapdoor -> isFull(trapdoor + 2 * step(BlockFace.DOWN))).forEach(this::layAsRug);
    }

    private void layAsRug(int trapdoor) {
        IntStream.range(0, 8).forEach(part -> closed[partOf(trapdoor, part)] = false);
        railings.remove(trapdoor);
    }

    private void add(int x, int y, int z, NativeBlockState state) {
        set(x, y, z, state.isAir() ? 0 : eighths(state));
        String name = BlockForms.nameOf(state);
        if (RAILINGS.stream().anyMatch(name::endsWith)) {
            railings.add(blockAt(x, y, z));
        }
        if (CLIMBED.stream().anyMatch(name::endsWith)) {
            climbed.add(blockAt(x, y, z));
        }
        if (name.endsWith(STAIRS)) {
            stairs.add(blockAt(x, y, z));
        }
        if (name.endsWith(STAIRS) && "top".equals(ProceduralBlocks.propertyValue(state, "half"))) {
            braces.add(blockAt(x, y, z));
        }
        if (name.endsWith(SLAB) && !"double".equals(ProceduralBlocks.propertyValue(state, "type"))) {
            slabs.put(blockAt(x, y, z), 2 * (y - minY) + ("top".equals(ProceduralBlocks.propertyValue(state, "type")) ? 1 : 0));
        }
        if (WINDOWS.stream().anyMatch(name::endsWith)) {
            windows.add(blockAt(x, y, z));
        }
        if (name.endsWith(TRAPDOOR) && "bottom".equals(ProceduralBlocks.propertyValue(state, "half")) && "false".equals(ProceduralBlocks.propertyValue(state, "open"))) {
            flatTrapdoors.add(blockAt(x, y, z));
        }
        if (name.endsWith(SHELF)) {
            shelves.add(blockAt(x, y, z));
        }
    }

    private void set(int x, int y, int z, int eighths) {
        if (x < minX || y < minY || z < minZ || 2 * (x - minX) >= width || 2 * (y - minY) >= height || 2 * (z - minZ) >= depth) {
            return;
        }
        for (int part = 0; part < 8; part++) {
            closed[cell(2 * (x - minX) + (part & 1), 2 * (y - minY) + (part >> 2), 2 * (z - minZ) + (part >> 1 & 1))] = (eighths >> part & 1) != 0;
        }
    }

    /** The eighths of its space a block fills: bit 0 to the east, bit 1 to the south, bit 2 above. */
    static int eighths(NativeBlockState state) {
        String name = BlockForms.nameOf(state);
        if (name.endsWith(SLAB)) {
            String type = ProceduralBlocks.propertyValue(state, "type");
            return "double".equals(type) ? WHOLE : "top".equals(type) ? WHOLE ^ LOWER_HALF : LOWER_HALF;
        }
        if (name.endsWith(STAIRS)) {
            return stairs(state);
        }
        return BlockForms.fillsBlock(state) || CLOSES.stream().anyMatch(name::endsWith) ? WHOLE : 0;
    }

    private static int stairs(NativeBlockState state) {
        BlockFace back = BlockFace.valueOf(ProceduralBlocks.propertyValue(state, "facing").toUpperCase(Locale.ROOT));
        String shape = ProceduralBlocks.propertyValue(state, "shape");
        int step = 0;
        for (int corner = 0; corner < 4; corner++) {
            boolean behind = isToward(back, corner);
            boolean left = isToward(back.turned(3), corner);
            boolean right = isToward(back.turned(1), corner);
            boolean filled = switch (shape == null ? "straight" : shape) {
                case "outer_left" -> behind && left;
                case "outer_right" -> behind && right;
                case "inner_left" -> behind || left;
                case "inner_right" -> behind || right;
                default -> behind;
            };
            step |= filled ? 1 << corner : 0;
        }
        return "top".equals(ProceduralBlocks.propertyValue(state, "half")) ? WHOLE ^ LOWER_HALF | step : LOWER_HALF | step << 4;
    }

    private static boolean isToward(BlockFace side, int corner) {
        return side.stepX() != 0 ? (corner & 1) == 1 == side.stepX() > 0 : corner >> 1 == 1 == side.stepZ() > 0;
    }

    int size() {
        return closed.length;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    int depth() {
        return depth;
    }

    int cell(int halfX, int halfY, int halfZ) {
        return (halfY * depth + halfZ) * width + halfX;
    }

    int halfX(int cell) {
        return cell % width;
    }

    int halfY(int cell) {
        return cell / (width * depth);
    }

    int halfZ(int cell) {
        return cell / width % depth;
    }

    /** From a cell to the one beside it. */
    int step(BlockFace side) {
        return side.stepX() + width * (side.stepZ() + depth * side.stepY());
    }

    boolean isOpen(int cell) {
        return !closed[cell];
    }

    /** Whether nothing of the cell's block is closed. */
    boolean isEmpty(int cell) {
        return IntStream.range(0, 8).allMatch(part -> isOpen(partOf(cell, part)));
    }

    boolean isFull(int cell) {
        return IntStream.range(0, 8).noneMatch(part -> isOpen(partOf(cell, part)));
    }

    private int partOf(int cell, int part) {
        return corner(cell) + cell(part & 1, part >> 2, part >> 1 & 1);
    }

    /** Whether the cell is at the border of the grid, which nothing of the object reaches. */
    boolean isBorder(int cell) {
        int halfX = halfX(cell);
        int halfY = halfY(cell);
        int halfZ = halfZ(cell);
        return halfX == 0 || halfY == 0 || halfZ == 0 || halfX == width - 1 || halfY == height - 1 || halfZ == depth - 1;
    }

    IrisBlockVector block(int cell) {
        return new IrisBlockVector(halfX(cell) / 2 + minX, halfY(cell) / 2 + minY, halfZ(cell) / 2 + minZ);
    }

    /** Whether the block of a cell is a railing, a pane or the like. */
    boolean isRailing(int cell) {
        return railings.contains(corner(cell));
    }

    boolean isClimbed(int cell) {
        return climbed.contains(corner(cell));
    }

    boolean isShelf(int cell) {
        return shelves.contains(corner(cell));
    }

    boolean isStairs(int cell) {
        return stairs.contains(corner(cell));
    }

    /** Whether the block of a cell is stairs that lead up or down in a direction. */
    boolean isFlight(int cell, int step) {
        int high = corner(cell) + cell(0, 1, 0);
        return isStairs(cell) && isOpen(high) != isOpen(high + Math.abs(step));
    }

    /** Whether the block of a cell is a slab with another half a block higher or lower beside it, as in steps made of slabs. */
    boolean isSlabStep(int cell) {
        Integer layer = slabs.get(corner(cell));
        return layer != null && Arrays.stream(BlockFace.values()).filter(side -> !side.isVertical()).map(side -> corner(cell) + 2 * step(side))
                .anyMatch(beside -> IntStream.rangeClosed(-1, 1).mapToObj(rise -> slabs.get(beside + cell(0, 2 * rise, 0))).anyMatch(next -> next != null && Math.abs(next - layer) == 1));
    }

    /** Whether the block of a cell is stairs under a beam or an arch, or others beside a window or a door. */
    boolean isRounding(int cell) {
        return braces.contains(corner(cell)) || isStairs(cell) && IntStream.range(0, 27).anyMatch(beside -> windows.contains(corner(cell) + cell(2 * (beside % 3 - 1), 2 * (beside / 9 - 1), 2 * (beside / 3 % 3 - 1))));
    }

    /** The first cell of the block a cell belongs to. */
    private int corner(int cell) {
        return cell(halfX(cell) & ~1, halfY(cell) & ~1, halfZ(cell) & ~1);
    }

    private int blockAt(int x, int y, int z) {
        return cell(2 * (x - minX), 2 * (y - minY), 2 * (z - minZ));
    }
}
