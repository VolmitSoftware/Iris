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

import java.util.HashMap;
import java.util.Map;

public class FloatingObjectFootprint {
    private final int footKy;
    private final int footKx;
    private final int footKz;
    private final long[] footprintXZ;

    private FloatingObjectFootprint(int footKy, int footKx, int footKz, long[] footprintXZ) {
        this.footKy = footKy;
        this.footKx = footKx;
        this.footKz = footKz;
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

        if (columnStats.isEmpty()) {
            return new FloatingObjectFootprint(cy, 0, 0, footprintArray);
        }
        long foot = resolveFootColumn(columnStats);
        return new FloatingObjectFootprint(columnStats.get(foot)[0], (int) (foot >> 32), (int) (foot & 0xFFFFFFFFL), footprintArray);
    }

    /** The column the object stands on: the tallest of those that reach its lowest layer, as a crown may lean out over the trunk. */
    private static long resolveFootColumn(Map<Long, int[]> columnStats) {
        long bestPacked = 0L;
        int tallestCount = 0;
        int lowest = Integer.MAX_VALUE;
        for (Map.Entry<Long, int[]> e : columnStats.entrySet()) {
            int[] stats = e.getValue();
            int count = stats[1];
            int low = stats[0];
            if (low < lowest || (low == lowest && count > tallestCount)) {
                tallestCount = count;
                lowest = low;
                bestPacked = e.getKey();
            }
        }
        return bestPacked;
    }

    public int getFootKy() {
        return footKy;
    }

    public int getFootKx() {
        return footKx;
    }

    public int getFootKz() {
        return footKz;
    }

    public long[] footprintXZ() {
        return footprintXZ;
    }
}
