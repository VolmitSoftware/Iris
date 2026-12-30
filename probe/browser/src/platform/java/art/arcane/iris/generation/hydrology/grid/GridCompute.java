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

package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;

/** The browser preview has no native OpenCL queue. Use the scalar lattice carver. */
public final class GridCompute {
    private GridCompute() {
    }

    public static String projectionApi() { return "CPU"; }

    public static boolean canProject() {
        return false;
    }

    public static int[] project(double[] data, int length, int columns, int words) {
        return null;
    }

    static boolean canSampleDensity() { return false; }

    static boolean sampleDensity(long[] graph, double[] x, double[] y, double[] z, int count, double[] out) {
        return false;
    }


    public static boolean hasTunnels() {
        return false;
    }

    public static TunnelProgram.Masks tunnels(TunnelProgram program, int x, int y, int z) {
        return null;
    }
}
