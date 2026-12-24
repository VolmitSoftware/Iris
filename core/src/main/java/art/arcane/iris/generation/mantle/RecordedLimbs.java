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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.mantle.RecordedChunks.Cell;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** The wood of a tree in the pieces that only leaves and vines join, each with those nearest to it. */
final class RecordedLimbs {
    private final List<Limb> limbs;

    private RecordedLimbs(List<Limb> limbs) {
        this.limbs = limbs;
    }

    /** Whether blocks that hang together stand on the land: with their wood, if they have any. */
    static boolean stands(List<Cell> blocks, WoodMaterials materials, Predicate<Cell> onLand) {
        boolean hasWood = false;
        boolean touchesLand = false;
        for (Cell cell : blocks) {
            boolean isWood = materials.isWood(cell);
            hasWood |= isWood;
            if ((isWood || !hasWood && !touchesLand) && onLand.test(cell)) {
                if (isWood) {
                    return true;
                }
                touchesLand = true;
            }
        }
        return !hasWood && touchesLand;
    }

    /** The limbs of blocks that hang together, or null when all their wood does without leaves. */
    static @Nullable RecordedLimbs of(List<Cell> blocks, WoodMaterials materials, Predicate<Cell> onLand) {
        Long2ObjectOpenHashMap<Cell> wood = new Long2ObjectOpenHashMap<>();
        Long2ObjectOpenHashMap<Cell> leaves = new Long2ObjectOpenHashMap<>();
        for (Cell cell : blocks) {
            (materials.isWood(cell) ? wood : leaves).put(keyOf(cell), cell);
        }
        List<Limb> limbs = new ArrayList<>();
        for (Cell start : blocks) {
            if (wood.remove(keyOf(start)) != null) {
                limbs.add(new Limb(RecordedObjects.flood(start, wood)));
            }
        }
        if (limbs.size() < 2) {
            return null;
        }
        shareOut(limbs, leaves);
        for (Limb limb : limbs) {
            limb.held = limb.cells.stream().anyMatch(onLand);
        }
        return new RecordedLimbs(limbs);
    }

    private static void shareOut(List<Limb> limbs, Long2ObjectOpenHashMap<Cell> leaves) {
        Long2IntOpenHashMap limbOf = new Long2IntOpenHashMap();
        limbOf.defaultReturnValue(-1);
        List<Cell> reached = new ArrayList<>();
        for (int index = 0; index < limbs.size(); index++) {
            for (Cell cell : limbs.get(index).cells) {
                limbOf.put(keyOf(cell), index);
                reached.add(cell);
            }
        }
        for (int next = 0; next < reached.size(); next++) {
            Cell from = reached.get(next);
            int index = limbOf.get(keyOf(from));
            Limb limb = limbs.get(index);
            RecordedObjects.around(from, (x, y, z) -> {
                long key = RecordedChunks.cellKey(x, y, z);
                Cell leaf = leaves.remove(key);
                if (leaf != null) {
                    limbOf.put(key, index);
                    limb.cells.add(leaf);
                    reached.add(leaf);
                    return;
                }
                int other = limbOf.get(key);
                if (other >= 0 && other != index) {
                    limb.beside.add(other);
                    limbs.get(other).beside.add(index);
                }
            });
        }
    }

    /** What falls when the wood of these places breaks off: those limbs, and the ones only they joined to the ground. */
    Cut cut(Predicate<Cell> broken) {
        boolean[] stays = new boolean[limbs.size()];
        boolean[] breaks = new boolean[limbs.size()];
        List<Integer> standing = new ArrayList<>();
        for (int index = 0; index < stays.length; index++) {
            Limb limb = limbs.get(index);
            stays[index] = limb.held;
            breaks[index] = !limb.held && limb.cells.subList(0, limb.wood).stream().anyMatch(broken);
            if (limb.held) {
                standing.add(index);
            }
        }
        for (int next = 0; next < standing.size(); next++) {
            limbs.get(standing.get(next)).beside.forEach((int beside) -> {
                if (!stays[beside] && !breaks[beside]) {
                    stays[beside] = true;
                    standing.add(beside);
                }
            });
        }
        List<Cell> falls = new ArrayList<>();
        int wood = 0;
        int lost = 0;
        for (int index = 0; index < stays.length; index++) {
            Limb limb = limbs.get(index);
            wood += limb.wood;
            if (!stays[index]) {
                lost += limb.wood;
                falls.addAll(limb.cells);
            }
        }
        return new Cut(falls, lost * 2 > wood);
    }

    private static long keyOf(Cell cell) {
        return RecordedChunks.cellKey(cell.x(), cell.y(), cell.z());
    }

    /** @param most whether it is more of the wood than what stays */
    record Cut(List<Cell> cells, boolean most) {
    }

    private static final class Limb {
        /** The wood first. */
        private final List<Cell> cells;
        private final int wood;
        private final IntOpenHashSet beside = new IntOpenHashSet();
        private boolean held;

        private Limb(List<Cell> cells) {
            this.cells = cells;
            this.wood = cells.size();
        }
    }
}
