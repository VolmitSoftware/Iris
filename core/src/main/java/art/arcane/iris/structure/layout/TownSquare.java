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

/**
 * The open middle of a town: round, with an outline no compass drew.
 *
 * @param radius how far it reaches on average, in blocks
 * @param level  the height of its ground
 * @param turn   how its outline is turned, as an angle
 */
record TownSquare(int x, int z, double radius, int level, double turn) {
    private static final double OVAL = 0.12D;
    private static final double UNEVEN = 0.06D;

    /** How far it reaches in a direction. */
    double edge(double angle) {
        return radius * (1 + OVAL * Math.sin(2 * angle + turn) + UNEVEN * Math.sin(3 * angle + 2.7D * turn));
    }

    boolean contains(int columnX, int columnZ) {
        double away = distance(columnX, columnZ);
        return away <= edge(Math.atan2(columnZ - z, columnX - x));
    }

    double distance(double toX, double toZ) {
        return Math.hypot(toX - x, toZ - z);
    }

    /** The columns it may cover. */
    LayoutBounds bounds() {
        int reach = (int) Math.ceil(radius * (1 + OVAL + UNEVEN));
        return new LayoutBounds(x - reach, z - reach, x + reach, z + reach);
    }
}
