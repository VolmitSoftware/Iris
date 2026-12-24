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
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.structure.layout.Masonry.Stone;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.Arrays;

/** Lets drawn masonry fall to ruin: takes off what no longer stands, crumbles the battlements and heaps the rubble at its foot. */
final class WallRuin {
    private static final double CRUMBLES = 0.85D;
    /** Over how many blocks battlements are gone or left together. */
    private static final int CRUMBLED = 6;
    /** How far a single column may stand out over the ones around it. */
    private static final int LONE = 2;
    private static final double RUBBLE = 0.42D;
    private static final int RUBBLE_REACH = 3;
    private static final double RUBBLE_UNEVEN = 1.6D;
    private static final int RUBBLE_LUMP = 3;
    /** How much of the rubble's top is broken into stairs rather than slabs. */
    private static final double STAIRS = 0.4D;
    private static final double MAX_RUBBLE = 4D;
    /** How far a worn wall may still reach out without a block under it. */
    private static final int OVERHANG = 2;

    private final WallDrawing wall;
    private final Masonry masonry;
    private final LayoutNoise noise;
    private final double decay;
    private final Standing standing;

    WallRuin(WallDrawing wall, LayoutNoise noise, double decay, Standing standing) {
        this.wall = wall;
        this.masonry = wall.masonry;
        this.noise = noise;
        this.decay = decay;
        this.standing = standing;
    }

    /** Tells the height up to which a column whose blocks reach up to {@code highest} still stands. */
    interface Standing {
        int left(int x, int z, int highest);
    }

    /** Tells which columns people walk on, where no rubble may lie. */
    interface Way {
        boolean leadsOver(int x, int z);
    }

    void wear(Way way) {
        Long2IntOpenHashMap highest = new Long2IntOpenHashMap();
        masonry.forEachRun((x, z, from, to) -> highest.merge(GroundWorks.key(x, z), to, Math::max));
        long[] columns = highest.keySet().toLongArray();
        Arrays.sort(columns);
        Long2DoubleOpenHashMap heaps = new Long2DoubleOpenHashMap();
        for (long column : columns) {
            int x = GroundWorks.x(column);
            int z = GroundWorks.z(column);
            int fallen = crumble(x, z, highest.get(column));
            if (fallen > 0) {
                spill(heaps, x, z, fallen * RUBBLE);
            }
        }
        masonry.settle(wall.draft, OVERHANG);
        topple(columns, highest);
        while (dropRungs(columns, highest)) {
            masonry.settle(wall.draft, OVERHANG);
        }
        long[] heaped = heaps.keySet().toLongArray();
        Arrays.sort(heaped);
        for (long column : heaped) {
            pile(GroundWorks.x(column), GroundWorks.z(column), heaps.get(column), way);
        }
    }

    /** Takes off what is gone of a column and returns how many blocks that was. */
    private int crumble(int x, int z, int highest) {
        double roll = noise.smooth(x, z + 4_001, CRUMBLED);
        int loose = highest;
        while (masonry.isLoose(x, loose, z)) {
            loose--;
        }
        if (roll < decay * CRUMBLES) {
            masonry.open(x, z, roll < decay * decay * CRUMBLES ? loose + 1 : highest, highest);
        }
        int top = Math.max(wall.draft.ground(x, z), standing.left(x, z, highest));
        int fallen = 0;
        for (int y = top + 1; y <= highest; y++) {
            fallen += masonry.has(x, y, z) ? 1 : 0;
        }
        masonry.open(x, z, top + 1, highest);
        return top == highest ? 0 : fallen;
    }

    /** Takes down what stands alone, high above everything beside it. */
    private void topple(long[] columns, Long2IntOpenHashMap highest) {
        Long2IntOpenHashMap tops = new Long2IntOpenHashMap(columns.length);
        for (long column : columns) {
            int x = GroundWorks.x(column);
            int z = GroundWorks.z(column);
            int top = highest.get(column);
            while (top > wall.draft.ground(x, z) && !masonry.has(x, top, z)) {
                top--;
            }
            tops.put(column, top);
        }
        for (long column : columns) {
            int x = GroundWorks.x(column);
            int z = GroundWorks.z(column);
            int beside = Integer.MIN_VALUE;
            for (int side = 0; side < 9; side++) {
                long next = GroundWorks.key(x + side / 3 - 1, z + side % 3 - 1);
                beside = side == 4 ? beside : Math.max(beside, tops.containsKey(next) ? tops.get(next) : wall.draft.ground(GroundWorks.x(next), GroundWorks.z(next)));
            }
            if (tops.get(column) > beside + LONE) {
                masonry.open(x, z, beside + LONE + 1, tops.get(column));
                tops.put(column, beside + LONE);
            }
        }
    }

    /** Takes off the rungs that lost the wall behind them and tells whether there were any. */
    private boolean dropRungs(long[] columns, Long2IntOpenHashMap highest) {
        boolean dropped = false;
        for (long column : columns) {
            int x = GroundWorks.x(column);
            int z = GroundWorks.z(column);
            for (int y = wall.draft.ground(x, z) + 1; y <= highest.get(column); y++) {
                Stone rung = masonry.at(x, y, z);
                if (!isRung(rung)) {
                    continue;
                }
                BlockFace behind = rung.shape().facing().opposite();
                int behindX = x + behind.stepX();
                int behindZ = z + behind.stepZ();
                Stone holds = masonry.at(behindX, y, behindZ);
                if (y > wall.draft.ground(behindX, behindZ) && (holds == null || isRung(holds))) {
                    masonry.open(x, z, y, y);
                    dropped = true;
                }
            }
        }
        return dropped;
    }

    private boolean isRung(Stone stone) {
        return stone != null && stone.blocks() == wall.materials.ladder().blocks();
    }

    private static void spill(Long2DoubleOpenHashMap heaps, int x, int z, double blocks) {
        double total = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int besideX = -RUBBLE_REACH; besideX <= RUBBLE_REACH; besideX++) {
                for (int besideZ = -RUBBLE_REACH; besideZ <= RUBBLE_REACH; besideZ++) {
                    double share = Math.max(0, RUBBLE_REACH + 0.6D - Math.hypot(besideX, besideZ));
                    if (pass == 0) {
                        total += share;
                    } else if (share > 0) {
                        heaps.addTo(GroundWorks.key(x + besideX, z + besideZ), blocks * share / total);
                    }
                }
            }
        }
    }

    private void pile(int x, int z, double heap, Way way) {
        if (way.leadsOver(x, z) || wall.draft.isOccupied(x, z) || wall.terrain.isWater(x, z)) {
            return;
        }
        double height = Math.min(MAX_RUBBLE, heap) + (noise.smooth(x + 41, z - 87, RUBBLE_LUMP) - 0.5D) * RUBBLE_UNEVEN;
        int ground = wall.draft.ground(x, z);
        int full = (int) Math.floor(height);
        for (int y = ground + 1; y <= ground + full; y++) {
            if (!masonry.has(x, y, z)) {
                masonry.put(x, y, z, wall.materials.main());
            }
        }
        if (height - full > 0.5D && full >= 0 && !masonry.has(x, ground + full + 1, z)) {
            double roll = noise.grain(x - 211, z + 173);
            masonry.put(x, ground + full + 1, z, wall.materials.main().cut(roll < STAIRS ? BlockShape.facing(BlockForm.STAIRS, WallDrawing.FACES[(int) (roll / STAIRS * 4)])
                    : BlockShape.of(BlockForm.SLAB)));
        }
    }
}
