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

package art.arcane.iris.generation.cave.field;

import java.util.Arrays;
import java.util.List;

/** The pillars one chunk carves around, found when the first open block asks for them. One per thread, reused. */
final class ChunkPillars {
    private static final int CHUNK_COLUMNS = 256;
    private static final int CHUNK_BLOCKS = 16;
    /** A block this close to a pillar touches its rock, so the pillar's biome paints that face. */
    private static final double TOUCHING_BLOCKS = 1.75D;
    /** How far off the floor or ceiling at a pillar's middle its painted ground may lie on a slope. */
    private static final double GROUND_SLOPE_BLOCKS = 4D;
    private static final double ROUNDING_SLACK = 1E-6D;

    private PillarStands stands;
    private int originX;
    private int originZ;
    private PillarStand[] near;
    /** Per pillar, the heights of the layer of cells being carved, and how far from its middle a block of each can still matter, squared. */
    private PillarStand.Level[] levels;
    private double[] farthest;
    private int words;
    private long[] standsByColumn = new long[0];
    private final boolean[] columnIsRead = new boolean[CHUNK_COLUMNS];

    void begin(PillarStands stands, int originX, int originZ) {
        this.stands = stands;
        this.originX = originX;
        this.originZ = originZ;
        this.near = null;
    }

    /** What a pillar makes of a block of an open room. A pillar is rock which other caves may not carve away either. */
    enum Cut {
        OPEN,
        OPEN_BY_PILLAR,
        PILLAR,
        PILLAR_FOOT
    }

    /** What the pillars leave of a block of an open room. */
    Cut cutAt(int column, int y) {
        if (near == null) {
            find();
        }
        if (near.length == 0) {
            return Cut.OPEN;
        }
        double x = originX + (column >> 4);
        double z = originZ + (column & 15);
        if (!columnIsRead[column]) {
            readColumn(column, x, z);
        }
        double unevenness = Double.NaN;
        boolean beside = false;
        for (int word = 0; word < words; word++) {
            for (long left = standsByColumn[(column * words) + word]; left != 0L; left &= left - 1L) {
                int index = (word * Long.SIZE) + Long.numberOfTrailingZeros(left);
                int slot = slotOf(index, y);
                PillarStand.Level level = levels[slot];
                double offX = x - level.axisX();
                double offZ = z - level.axisZ();
                if ((offX * offX) + (offZ * offZ) > farthest[slot]) {
                    continue;
                }
                PillarStand stand = near[index];
                double smooth = stand.smoothOutside(x, z, level);
                if (smooth - stand.grain() > farthestThatCounts()) {
                    continue;
                }
                double outside = smooth;
                if (smooth + stand.grain() > 0D) {
                    if (Double.isNaN(unevenness)) {
                        unevenness = stands.unevennessAt(x, y, z);
                    }
                    outside = smooth + (unevenness * stand.grain());
                }
                if (outside <= 0D) {
                    return stand.bears(x, y, z) ? Cut.PILLAR : Cut.PILLAR_FOOT;
                }
                beside |= stands.painted() && paints(stand, outside, y);
            }
        }
        return beside ? Cut.OPEN_BY_PILLAR : Cut.OPEN;
    }

    private int slotOf(int index, int y) {
        int slot = (index * ChunkLattice.CELL_BLOCKS) + (y & (ChunkLattice.CELL_BLOCKS - 1));
        PillarStand.Level level = levels[slot];
        if (level == null || level.y() != y) {
            PillarStand stand = near[index];
            level = stand.level(y);
            levels[slot] = level;
            double blocks = stand.farthest(level, farthestThatCounts() + stand.grain()) + ROUNDING_SLACK;
            farthest[slot] = blocks < 0D ? -1D : blocks * blocks;
        }
        return slot;
    }

    /** How far outside its rock a pillar may change a block. */
    private double farthestThatCounts() {
        return stands.painted() ? margin() : 0D;
    }

    private boolean paints(PillarStand stand, double outside, double y) {
        return outside < TOUCHING_BLOCKS
                || outside < stands.ring() && Math.min(stand.above(y), stand.below(y)) <= GROUND_SLOPE_BLOCKS;
    }

    private double margin() {
        return Math.max(TOUCHING_BLOCKS, stands.ring());
    }

    private void find() {
        List<PillarStand> found = stands.near(originX, originZ, CHUNK_BLOCKS, margin());
        near = found.toArray(new PillarStand[0]);
        levels = new PillarStand.Level[near.length * ChunkLattice.CELL_BLOCKS];
        farthest = new double[levels.length];
        words = (near.length + Long.SIZE - 1) / Long.SIZE;
        if (standsByColumn.length < words * CHUNK_COLUMNS) {
            standsByColumn = new long[words * CHUNK_COLUMNS];
        }
        Arrays.fill(columnIsRead, false);
    }

    private void readColumn(int column, double x, double z) {
        Arrays.fill(standsByColumn, column * words, (column + 1) * words, 0L);
        for (int index = 0; index < near.length; index++) {
            PillarStand stand = near[index];
            if (Math.hypot(x - stand.x(), z - stand.z()) <= stand.reach() + margin()) {
                standsByColumn[(column * words) + (index / Long.SIZE)] |= 1L << (index % Long.SIZE);
            }
        }
        columnIsRead[column] = true;
    }
}
