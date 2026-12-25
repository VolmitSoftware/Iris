/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.structure.object;

import art.arcane.iris.structure.object.IrisObject;

import java.util.HashMap;
import java.util.Map;

public class FloatingObjectFootprint {
    private final int lowestSolidKeyY;
    private final int tallestKx;
    private final int tallestKz;
    private final long[] footprintXZ;

    private FloatingObjectFootprint(int lowestSolidKeyY, int tallestKx, int tallestKz, long[] footprintXZ) {
        this.lowestSolidKeyY = lowestSolidKeyY;
        this.tallestKx = tallestKx;
        this.tallestKz = tallestKz;
        this.footprintXZ = footprintXZ;
    }

    /**
     * Memoized per object instance, never in a global map: loadKey + declared dimensions is
     * not unique across packs or across hotloads (a block edit keeps the header W/H/D), so a
     * shared key space served stale or foreign footprints. A reload builds a new IrisObject,
     * which drops the memo for free.
     */
    public static FloatingObjectFootprint compute(IrisObject obj) {
        return obj.floatingFootprint.aquire(() -> doCompute(obj));
    }

    private static FloatingObjectFootprint doCompute(IrisObject obj) {
        int cy = obj.getCenter().getBlockY();
        Map<Long, int[]> columnStats = new HashMap<>();

        obj.getBlocks().forEach((key, bd) -> {
            if (!bd.isSolid()) {
                return;
            }
            int kx = key.getBlockX();
            int ky = key.getBlockY();
            int kz = key.getBlockZ();
            long packed = ((long) kx << 32) | (kz & 0xFFFFFFFFL);
            int[] stats = columnStats.get(packed);
            if (stats == null) {
                stats = new int[]{ky, 1};
                columnStats.put(packed, stats);
            } else {
                if (ky < stats[0]) {
                    stats[0] = ky;
                }
                stats[1]++;
            }
        });

        long[] footprintArray = new long[columnStats.size()];
        int idx = 0;
        for (Long packed : columnStats.keySet()) {
            footprintArray[idx++] = packed;
        }

        long tallestPacked = resolveTallestColumn(columnStats);
        int lowestSolidKeyY = columnStats.isEmpty() ? cy : columnStats.get(tallestPacked)[0];
        int tallestKx = columnStats.isEmpty() ? 0 : (int) (tallestPacked >> 32);
        int tallestKz = columnStats.isEmpty() ? 0 : (int) (tallestPacked & 0xFFFFFFFFL);
        return new FloatingObjectFootprint(lowestSolidKeyY, tallestKx, tallestKz, footprintArray);
    }

    private static long resolveTallestColumn(Map<Long, int[]> columnStats) {
        long bestPacked = 0L;
        int tallestCount = 0;
        int tallestLow = Integer.MAX_VALUE;
        for (Map.Entry<Long, int[]> e : columnStats.entrySet()) {
            int[] stats = e.getValue();
            int count = stats[1];
            int low = stats[0];
            if (count > tallestCount || (count == tallestCount && low < tallestLow)) {
                tallestCount = count;
                tallestLow = low;
                bestPacked = e.getKey();
            }
        }
        return bestPacked;
    }

    public int getLowestSolidKeyY() {
        return lowestSolidKeyY;
    }

    public int getTallestKx() {
        return tallestKx;
    }

    public int getTallestKz() {
        return tallestKz;
    }

    public long[] footprintXZ() {
        return footprintXZ;
    }
}
