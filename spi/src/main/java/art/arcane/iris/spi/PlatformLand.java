/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.spi;

import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;

import java.util.List;

/** The land of the dimensions that Iris does not generate, as the running game knows it. */
public interface PlatformLand {
    NativeLand game();

    /** Whether Iris generates this dimension or put it there. Server thread only for {@link NativeLand#dimensions()}. */
    boolean madeByIris(NativeLandDimension dimension);

    /** What mods made of a biome in code, or null when its file from {@link #game()} already says so. */
    default LiveBiome biome(String key) {
        return null;
    }

    /** {@code features} holds the keys of the placed features, one list per generation step. */
    record LiveBiome(float temperature, boolean hasPrecipitation, List<List<String>> features) {
    }
}
