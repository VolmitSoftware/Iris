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

/** Packs quart coordinates into the long keys biome caches use. */
public final class QuartKeys {
    private static final long HORIZONTAL_MASK = 67108863L;
    private static final long VERTICAL_MASK = 4095L;
    private static final long LOW_INT_MASK = 4294967295L;

    private QuartKeys() {
    }

    public static long quart(int quartX, int quartY, int quartZ) {
        return ((quartX & HORIZONTAL_MASK) << 38)
                | ((quartZ & HORIZONTAL_MASK) << 12)
                | (quartY & VERTICAL_MASK);
    }

    public static long column(int quartX, int quartZ) {
        return ((long) quartX << 32) ^ (quartZ & LOW_INT_MASK);
    }
}
