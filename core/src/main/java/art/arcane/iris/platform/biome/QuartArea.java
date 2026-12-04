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

package art.arcane.iris.platform.biome;

/** The quart columns a block radius around a point covers, visited row by row along Z. */
public record QuartArea(int minQuartX, int maxQuartX, int minQuartZ, int maxQuartZ) {
    public static QuartArea around(int blockX, int blockZ, int radius) {
        return new QuartArea((blockX - radius) >> 2, (blockX + radius) >> 2,
                (blockZ - radius) >> 2, (blockZ + radius) >> 2);
    }

    public int columnCount() {
        return (maxQuartX - minQuartX + 1) * (maxQuartZ - minQuartZ + 1);
    }

    public void forEachColumn(ColumnVisitor visitor) {
        for (int quartZ = minQuartZ; quartZ <= maxQuartZ; quartZ++) {
            for (int quartX = minQuartX; quartX <= maxQuartX; quartX++) {
                visitor.visit(quartX, quartZ);
            }
        }
    }

    @FunctionalInterface
    public interface ColumnVisitor {
        void visit(int quartX, int quartZ);
    }
}
