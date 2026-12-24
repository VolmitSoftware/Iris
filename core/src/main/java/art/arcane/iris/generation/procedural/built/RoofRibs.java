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
 * The stripes on one round roof, which run from its edge to its tip.
 *
 * @param reach  the furthest a block of it is from the middle
 * @param fromY  where the stripes start
 * @param height how far up the tip is
 */
record RoofRibs(double middleX, double middleZ, double reach, double fromY, double height) {
    /** Closer to the tip stripes would only be specks. */
    private static final double TIP = 1.2;

    boolean covers(int x, int z) {
        return awayFrom(x, z) <= reach;
    }

    double awayFrom(int x, int z) {
        return Math.hypot(x + 0.5 - middleX, z + 0.5 - middleZ);
    }

    /**
     * @param count how many stripes there are
     * @param twist how many turns they make
     */
    boolean isStripe(int x, int y, int z, int count, double twist) {
        if (awayFrom(x, z) < TIP) {
            return false;
        }
        double around = Math.atan2(z + 0.5 - middleZ, x + 0.5 - middleX) / (2 * Math.PI);
        double up = Math.clamp((y + 0.5 - fromY) / height, 0, 1);
        return Math.floorMod((int) Math.floor(count * 2 * (around + twist * up)), 2) == 1;
    }
}
