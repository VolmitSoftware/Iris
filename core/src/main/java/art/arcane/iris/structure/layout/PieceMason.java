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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

/** Opens hand-built objects up underground: digs out what is behind their doors in use, and fills the other doors. Caps stay shut. */
final class PieceMason {
    /** Ground no cell lies above, for an object that is buried all over. */
    static final IntBinaryOperator NO_SKY = (x, z) -> Integer.MAX_VALUE;

    private final Diggings rock;
    private final BuildBlock wall;

    /** @param wall what a door is filled with where the object has no full block around it */
    PieceMason(Diggings rock, BuildBlock wall) {
        this.rock = rock;
        this.wall = wall;
    }

    /** The object that was placed for a piece; null when it was skipped. */
    static PlacedStructurePiece placed(FittedPiece piece, List<PlacedStructurePiece> placed) {
        LayoutBounds columns = piece.columns();
        for (PlacedStructurePiece candidate : placed) {
            if (candidate.getMinX() == columns.minX() && candidate.getMinZ() == columns.minZ()
                    && (piece.isFollowing() ? piece.option().key().equals(candidate.getObject().getLoadKey()) : candidate.getMinY() == piece.y())) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * @param stands what was placed for the piece; null leaves its box solid but for the ways through its doors
     * @param ground the world height of a column's ground, over which nothing has to be dug
     * @param whole  whether everything the object leaves free of its box is dug out
     */
    void hollow(FittedPiece piece, PlacedStructurePiece stands, IntBinaryOperator ground, boolean whole) {
        Deque<int[]> ways = doors(piece, stands, false);
        if (whole) {
            forEachFree(piece.box(), ground, (x, y, z) -> rock.open(x, y, z, false));
        } else {
            clear(piece, ground, ways);
        }
    }

    /** Opens the doorway of a cap and leaves the rest as saved: its blocks stay, and the rock behind them does too. */
    void close(FittedPiece cap, PlacedStructurePiece stands, IntBinaryOperator ground) {
        clear(cap, ground, doors(cap, stands, true));
    }

    /** Leaves a piece in the open as saved, and digs out what it saved as air. */
    void spare(PlacedStructurePiece stands) {
        keep(stands);
    }

    /** Opens the doors in use and fills the others, unless they stay as saved; returns where one comes in. */
    private Deque<int[]> doors(FittedPiece piece, PlacedStructurePiece stands, boolean isCap) {
        Map<Long, NativeBlockState> full = keep(stands);
        Deque<int[]> ways = new ArrayDeque<>();
        for (int door = 0; door < piece.doors().size(); door++) {
            if (piece.isUsed(door)) {
                dig(piece, piece.doors().get(door), isCap, full, ways);
            } else if (piece.doors().get(door).cuts()) {
                fill(piece.doors().get(door), full);
            }
        }
        return ways;
    }

    /** Digs out what the ways lead into and what the object encloses. */
    private void clear(FittedPiece piece, IntBinaryOperator ground, Deque<int[]> ways) {
        flood(piece, ground, ways);
        openEnclosed(piece.box(), ground);
    }

    /** Digs out what the object shuts off inside of its box, such as a cell behind bars. */
    void openEnclosed(LayoutBox box, IntBinaryOperator ground) {
        Enclosed enclosed = new Enclosed(box);
        forEachFree(box, ground, (x, y, z) -> {
            if (enclosed.has(x, y, z)) {
                rock.open(x, y, z, false);
            }
        });
    }

    private void forEachFree(LayoutBox box, IntBinaryOperator ground, Excavation.Cell visitor) {
        for (int x = box.columns().minX(); x <= box.columns().maxX(); x++) {
            for (int z = box.columns().minZ(); z <= box.columns().maxZ(); z++) {
                int highest = Math.min(box.maxY(), ground.applyAsInt(x, z));
                for (int y = box.minY(); y <= highest; y++) {
                    if (!rock.isKept(x, y, z)) {
                        visitor.at(x, y, z);
                    }
                }
            }
        }
    }

    /** Digs out everything one can get to through the doors in use, but not the rock under them that has no floor of the object below it. */
    private void flood(FittedPiece piece, IntBinaryOperator ground, Deque<int[]> next) {
        LayoutBox box = piece.box();
        int floor = piece.lowestDoor();
        LongOpenHashSet seen = new LongOpenHashSet();
        while (!next.isEmpty()) {
            int[] cell = next.poll();
            int x = cell[0];
            int y = cell[1];
            int z = cell[2];
            if (y < box.minY() || y > box.maxY() || !box.columns().contains(x, z) || rock.isKept(x, y, z)
                    || !seen.add(Excavation.key(x, y, z)) || y < floor && !isOverObject(x, y, z, box.minY())) {
                continue;
            }
            if (y <= ground.applyAsInt(x, z)) {
                rock.open(x, y, z, false);
            }
            for (int[] step : Excavation.AROUND) {
                next.add(new int[]{x + step[0], y + step[1], z + step[2]});
            }
        }
    }

    private boolean isOverObject(int x, int y, int z, int lowest) {
        for (int below = y - 1; below >= lowest; below--) {
            if (rock.isKept(x, below, z)) {
                return true;
            }
        }
        return false;
    }

    /** Leaves the blocks of the object alone, and tells which of them are full ones. */
    private Map<Long, NativeBlockState> keep(PlacedStructurePiece stands) {
        Map<Long, NativeBlockState> full = new LinkedHashMap<>();
        if (stands == null) {
            return full;
        }
        for (Map.Entry<IrisBlockVector, NativeBlockState> block : stands.getObject().getBlocks()) {
            IrisBlockVector turned = stands.getRotation().rotate(block.getKey().clone());
            int x = stands.getX() + turned.getBlockX();
            int y = stands.getY() + turned.getBlockY();
            int z = stands.getZ() + turned.getBlockZ();
            if (block.getValue().isAir()) {
                rock.open(x, y, z, false);
                continue;
            }
            rock.keep(x, y, z);
            if (block.getValue().isOccluding()) {
                full.put(Excavation.key(x, y, z), stands.getRotation().rotate(block.getValue(), 0, 0, 0));
            }
        }
        return full;
    }

    /**
     * From the outermost row or layer of the object in through the opening, and on through a thick wall to the first space
     * behind it. A cap is that wall, so nothing is broken behind its opening. A door that stays as saved only shows the way.
     */
    private void dig(FittedPiece piece, PieceDoor door, boolean isCap, Map<Long, NativeBlockState> full, Deque<int[]> ways) {
        LayoutBox box = piece.box();
        int recess = door.recess(box);
        int deepest = door.isFlat() ? box.maxY() - box.minY() + 1 : door.side().stepX() == 0 ? box.columns().depth() : box.columns().width();
        for (int row = -recess; row < deepest - recess; row++) {
            PieceDoor at = door.movedOut(-row);
            LayoutBounds columns = at.columns();
            boolean isBehind = row > 0 && (isCap || isPassable(at));
            for (int x = columns.minX(); x <= columns.maxX(); x++) {
                for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                    for (int y = at.y(); y < at.y() + at.height(); y++) {
                        ways.add(new int[]{x, y, z});
                        if (!isBehind && door.cuts() && (!rock.isKept(x, y, z) || full.containsKey(Excavation.key(x, y, z)))) {
                            rock.open(x, y, z, false);
                        }
                    }
                }
            }
            if (isBehind) {
                return;
            }
        }
    }

    private boolean isPassable(PieceDoor door) {
        LayoutBounds columns = door.columns();
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (!rock.isKept(x, door.y(), z) && (door.height() == 1 || !rock.isKept(x, door.y() + 1, z))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void fill(PieceDoor door, Map<Long, NativeBlockState> full) {
        BuildBlock block = around(door, full);
        for (int x = door.columns().minX(); x <= door.columns().maxX(); x++) {
            for (int z = door.columns().minZ(); z <= door.columns().maxZ(); z++) {
                for (int y = door.y(); y < door.y() + door.height(); y++) {
                    rock.keep(x, y, z);
                    rock.put(x, y, z, block);
                }
            }
        }
    }

    /** The full block that stands most often around the opening, or in the object when none does. */
    private BuildBlock around(PieceDoor door, Map<Long, NativeBlockState> full) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        BlockFace along = door.side().turned(1);
        int beyond = door.isFlat() ? 0 : 1;
        LayoutBounds wide = door.isFlat() ? door.columns().grown(1) : along.stepX() == 0
                ? new LayoutBounds(door.columns().minX(), door.columns().minZ() - 1, door.columns().maxX(), door.columns().maxZ() + 1)
                : new LayoutBounds(door.columns().minX() - 1, door.columns().minZ(), door.columns().maxX() + 1, door.columns().maxZ());
        for (int x = wide.minX(); x <= wide.maxX(); x++) {
            for (int z = wide.minZ(); z <= wide.maxZ(); z++) {
                for (int y = door.y() - beyond; y < door.y() + door.height() + beyond; y++) {
                    NativeBlockState beside = door.columns().contains(x, z) && y >= door.y() && y < door.y() + door.height() ? null : full.get(Excavation.key(x, y, z));
                    if (beside != null) {
                        counts.merge(beside.key(), 1, Integer::sum);
                    }
                }
            }
        }
        if (counts.isEmpty()) {
            full.values().forEach(block -> counts.merge(block.key(), 1, Integer::sum));
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(block -> BuildBlock.exact(wall.role(), block.getKey(), BlockShape.FULL)).orElse(wall);
    }

    /** What the object shuts off from the outside of its box, which is hollow even where no door leads. */
    private final class Enclosed {
        private final LayoutBox box;
        private final int height;
        private final int depth;
        private final BitSet outside;

        private Enclosed(LayoutBox box) {
            this.box = box;
            this.height = box.maxY() - box.minY() + 1;
            this.depth = box.columns().depth();
            this.outside = new BitSet(box.columns().width() * height * depth);
            Deque<int[]> next = new ArrayDeque<>();
            forEachFree(box, NO_SKY, (x, y, z) -> {
                if (y == box.minY() || y == box.maxY() || x == box.columns().minX() || x == box.columns().maxX() || z == box.columns().minZ() || z == box.columns().maxZ()) {
                    next.add(new int[]{x, y, z});
                }
            });
            while (!next.isEmpty()) {
                int[] cell = next.poll();
                if (cell[1] < box.minY() || cell[1] > box.maxY() || !box.columns().contains(cell[0], cell[2]) || rock.isKept(cell[0], cell[1], cell[2])
                        || outside.get(index(cell[0], cell[1], cell[2]))) {
                    continue;
                }
                outside.set(index(cell[0], cell[1], cell[2]));
                for (int[] step : Excavation.AROUND) {
                    next.add(new int[]{cell[0] + step[0], cell[1] + step[1], cell[2] + step[2]});
                }
            }
        }

        private boolean has(int x, int y, int z) {
            return !outside.get(index(x, y, z));
        }

        private int index(int x, int y, int z) {
            return ((x - box.columns().minX()) * depth + z - box.columns().minZ()) * height + y - box.minY();
        }
    }
}
