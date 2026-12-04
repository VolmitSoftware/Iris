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

package art.arcane.iris.generation.mantle;

/**
 * Per-thread memo of the two warp samples at snapped warp coordinates, plus the last warped point so a sampler can
 * read all three warped coordinates after one lookup.
 */
final class CaveWarpCache {
    private static final int SLOTS = 256;

    final double[] warpA = new double[SLOTS];
    final double[] warpB = new double[SLOTS];
    double warpedX;
    double warpedY;
    double warpedZ;
    private final boolean[] filled = new boolean[SLOTS];
    private final int[] snappedX = new int[SLOTS];
    private final int[] snappedY = new int[SLOTS];
    private final int[] snappedZ = new int[SLOTS];

    static int slot(int sx, int sy, int sz) {
        int hash = sx * 73428767;
        hash ^= sy * 91227153;
        hash ^= sz * 43828939;
        hash ^= hash >>> 16;
        return hash & (SLOTS - 1);
    }

    boolean holds(int slot, int sx, int sy, int sz) {
        return filled[slot] && snappedX[slot] == sx && snappedY[slot] == sy && snappedZ[slot] == sz;
    }

    void claim(int slot, int sx, int sy, int sz) {
        filled[slot] = true;
        snappedX[slot] = sx;
        snappedY[slot] = sy;
        snappedZ[slot] = sz;
    }
}
