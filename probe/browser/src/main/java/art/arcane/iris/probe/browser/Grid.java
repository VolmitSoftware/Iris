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

package art.arcane.iris.probe.browser;

/**
 * The cells of a map, a step apart. The cell at column and row lies at x and z, and the others are counted from it, as
 * the engine does it for its centre: static noise changes with the last bit of a position.
 */
public record Grid(double x, double z, double step, int column, int row, int width) {
    double xOf(int index) {
        return x + (index - column) * step;
    }

    double zOf(int index) {
        return z + (index - row) * step;
    }
}
