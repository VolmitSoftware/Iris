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
package art.arcane.iris.generation.procedural.built;

/**
 * What bends the shape of a roof away from straight slopes, with every range rolled.
 *
 * @param bend     blocks the tip or the ridge hangs over
 * @param toward   the way it hangs, as quarter turns from east to south
 * @param tilt     blocks one end of the ridge is higher than the other
 * @param tiltsUp  whether the higher end is the one toward the east or south
 * @param bulge    blocks it swells past its foot
 * @param sweep    blocks the corners of the eaves curl up
 * @param sag      blocks the middle of the ridge hangs below its ends
 * @param spots    how much of it is covered in spots, from 0 to 1
 * @param seed     what its spots are drawn from
 */
record RoofCurves(int bend, int toward, int tilt, boolean tiltsUp, int bulge, int sweep, int sag, double spots, long seed) {
    static final RoofCurves NONE = new RoofCurves(0, 0, 0, false, 0, 0, 0, 0, 0);

    /** Beyond so many blocks for every block of sweep an eave is level. */
    private static final double CURL = 2.6;
    private static final double LEAST_CURL = 4;

    /**
     * The share of the curl a point has by its distance from one of the two edges that meet at a corner.
     *
     * @param length how long the other edge is
     */
    static double curl(double sweep, double length, double inward) {
        double wide = Math.min(length / 2, Math.max(LEAST_CURL, CURL * sweep));
        double left = Math.clamp((wide - inward) / (wide - 0.5), 0, 1);
        return left * left;
    }

    double angle() {
        return toward * Math.PI / 2;
    }
}
