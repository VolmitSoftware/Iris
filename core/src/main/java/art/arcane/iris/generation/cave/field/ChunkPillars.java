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

    private PillarStands stands;
    private int originX;
    private int originZ;
    private PillarStand[] near;
    private int words;
    private long[] standsByColumn = new long[0];
    private final boolean[] columnIsRead = new boolean[CHUNK_COLUMNS];

    void begin(PillarStands stands, int originX, int originZ) {
        this.stands = stands;
        this.originX = originX;
        this.originZ = originZ;
        this.near = null;
    }

    /** What the pillars leave of a block of an open room. */
    LatticeShape.Cut cutAt(int column, int y) {
        if (near == null) {
            find();
        }
        if (near.length == 0) {
            return LatticeShape.Cut.OPEN;
        }
        double x = originX + (column >> 4);
        double z = originZ + (column & 15);
        if (!columnIsRead[column]) {
            readColumn(column, x, z);
        }
        double unevenness = Double.NaN;
        double farthestThatCounts = stands.painted() ? margin() : 0D;
        boolean beside = false;
        for (int word = 0; word < words; word++) {
            for (long left = standsByColumn[(column * words) + word]; left != 0L; left &= left - 1L) {
                PillarStand stand = near[(word * Long.SIZE) + Long.numberOfTrailingZeros(left)];
                double smooth = stand.smoothOutside(x, y, z);
                if (smooth - stand.grain() > farthestThatCounts) {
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
                    return stand.bears(x, y, z) ? LatticeShape.Cut.PILLAR : LatticeShape.Cut.PILLAR_FOOT;
                }
                beside |= stands.painted() && paints(stand, outside, y);
            }
        }
        return beside ? LatticeShape.Cut.OPEN_BY_PILLAR : LatticeShape.Cut.OPEN;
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
