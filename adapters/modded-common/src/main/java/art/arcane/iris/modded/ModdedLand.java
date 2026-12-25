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

package art.arcane.iris.modded;

import art.arcane.iris.modded.catalog.ModdedWorldgenCatalogs;
import art.arcane.iris.modded.catalog.ModdedWorldgenCatalogs.CaptureResult;
import art.arcane.iris.pack.catalog.CatalogBiome;
import art.arcane.iris.pack.catalog.WorldgenCatalog;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLand;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The game's land with the biomes of the worldgen catalog, which has what mods changed in code. */
final class ModdedLand implements PlatformLand {
    private final NativeLand game;
    private final CompletableFuture<WorldgenCatalog> catalog;
    private Map<String, LiveBiome> biomes;

    ModdedLand(NativeLand game, CompletableFuture<WorldgenCatalog> catalog) {
        this.game = game;
        this.catalog = catalog;
    }

    static ModdedLand of(NativeModdedServer server, NativeModdedLoader loader) {
        return new ModdedLand(new NativeModdedLand(server, loader), ModdedWorldgenCatalogs.latest()
                .map(CompletableFuture::completedFuture)
                .orElseGet(() -> ModdedWorldgenCatalogs.capture(server).thenApply(CaptureResult::catalog)));
    }

    @Override
    public NativeLand game() {
        return game;
    }

    @Override
    public boolean madeByIris(NativeLandDimension dimension) {
        return NativeModdedLand.generator(dimension, IrisModdedChunkGenerator.class) != null;
    }

    @Override
    public synchronized LiveBiome biome(String key) {
        if (biomes == null) {
            Map<String, LiveBiome> read = new HashMap<>();
            for (CatalogBiome biome : catalog.join().biomes()) {
                read.put(biome.key(), new LiveBiome(biome.temperature(), biome.hasPrecipitation(), biome.featureSteps()));
            }
            biomes = read;
        }
        return biomes.get(key);
    }
}
