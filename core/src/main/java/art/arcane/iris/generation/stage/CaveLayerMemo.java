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

package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import java.util.Arrays;

final class CaveLayerMemo {
    private static final int SLOTS = 4;

    private final Layers[] floor = new Layers[SLOTS];
    private final Layers[] ceiling = new Layers[SLOTS];
    private int floorCount;
    private int ceilingCount;

    void reset() {
        Arrays.fill(floor, 0, floorCount, null);
        Arrays.fill(ceiling, 0, ceilingCount, null);
        floorCount = 0;
        ceilingCount = 0;
    }

    KList<NativeBlockState> floor(IrisBiome biome) {
        return find(floor, floorCount, biome);
    }

    KList<NativeBlockState> ceiling(IrisBiome biome) {
        return find(ceiling, ceilingCount, biome);
    }

    void rememberFloor(IrisBiome biome, KList<NativeBlockState> blocks) {
        if (floorCount < SLOTS) {
            floor[floorCount++] = new Layers(biome, blocks);
        }
    }

    void rememberCeiling(IrisBiome biome, KList<NativeBlockState> blocks) {
        if (ceilingCount < SLOTS) {
            ceiling[ceilingCount++] = new Layers(biome, blocks);
        }
    }

    private static KList<NativeBlockState> find(Layers[] entries, int count, IrisBiome biome) {
        for (int index = 0; index < count; index++) {
            if (entries[index].biome() == biome) {
                return entries[index].blocks();
            }
        }
        return null;
    }

    private record Layers(IrisBiome biome, KList<NativeBlockState> blocks) {
    }
}
