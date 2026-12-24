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

/** The shape of a floor seen from above, within its box. */
enum PlanShape {
    SQUARE,
    OCTAGON,
    ROUND,
    /** As round, but as wide as a round box, which keeps a few more of its corners. */
    DISC;

    /** The share of an octagon's width its corners take off each side. */
    private static final double CUT_CORNER = 0.29;
    private static final int SHORTEST_SIDE = 3;

    /**
     * How many blocks a column is inward of the edge, measured square to it; negative outside.
     *
     * @param radius half the width of the box
     */
    double inward(double fromMiddleX, double fromMiddleZ, double radius) {
        double acrossX = radius - 0.5 - Math.abs(fromMiddleX);
        double acrossZ = radius - 0.5 - Math.abs(fromMiddleZ);
        return switch (this) {
            case SQUARE -> Math.min(acrossX, acrossZ);
            case OCTAGON -> Math.min(Math.min(acrossX, acrossZ), (acrossX + acrossZ - cutCorner(2 * radius)) * Math.sqrt(0.5));
            case ROUND -> radius - 0.08 - Math.hypot(fromMiddleX, fromMiddleZ);
            case DISC -> radius - Math.hypot(fromMiddleX, fromMiddleZ);
        };
    }

    /** The straight sides stay wide enough for a door. */
    private static double cutCorner(double width) {
        return Math.min(Math.round(width * CUT_CORNER), Math.floor((width - SHORTEST_SIDE) / 2));
    }
}
