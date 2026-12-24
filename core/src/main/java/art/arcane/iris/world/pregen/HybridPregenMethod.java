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

package art.arcane.iris.world.pregen;

import art.arcane.volmlib.util.mantle.runtime.Mantle;
import org.bukkit.World;

import java.util.List;
import java.util.function.BooleanSupplier;

public class HybridPregenMethod implements PregeneratorMethod {
    private final PregeneratorMethod inWorld;
    private final World world;

    public HybridPregenMethod(World world, int threads) {
        this(world, new AsyncOrMedievalPregenMethod(world, threads));
    }

    private HybridPregenMethod(World world, PregeneratorMethod inWorld) {
        this.world = world;
        this.inWorld = inWorld;
    }

    public static HybridPregenMethod strictSerial(World world) {
        return new HybridPregenMethod(world, AsyncOrMedievalPregenMethod.strictSerial(world));
    }

    @Override
    public String getMethod(int x, int z) {
        return "Hybrid<" + inWorld.getMethod(x, z) + ">";
    }

    @Override
    public void init() {
        inWorld.init();
    }

    @Override
    public void finish(BooleanSupplier stopped) {
        inWorld.finish(stopped);
    }

    @Override
    public void close() {
        inWorld.close();
    }

    @Override
    public void save() {
        inWorld.save();
    }

    @Override
    public boolean supportsRegions(int x, int z, PregenListener listener) {
        return inWorld.supportsRegions(x, z, listener);
    }

    @Override
    public void generateRegion(int x, int z, PregenListener listener) {
        inWorld.generateRegion(x, z, listener);
    }

    @Override
    public void generateChunk(int x, int z, PregenListener listener) {
        inWorld.generateChunk(x, z, listener);
    }

    @Override
    public void onRegionBounds(int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        inWorld.onRegionBounds(minRegionX, minRegionZ, maxRegionX, maxRegionZ);
    }

    @Override
    public void onChunkGenerationFailed(int chunkX, int chunkZ, Throwable failure) {
        inWorld.onChunkGenerationFailed(chunkX, chunkZ, failure);
    }

    @Override
    public void onRegionsAhead(List<long[]> regions) {
        inWorld.onRegionsAhead(regions);
    }

    @Override
    public boolean isPrepared(int regionX, int regionZ) {
        return inWorld.isPrepared(regionX, regionZ);
    }

    @Override
    public void onRegionSubmitted(int regionX, int regionZ) {
        inWorld.onRegionSubmitted(regionX, regionZ);
    }

    @Override
    public int inFlightChunks() {
        return inWorld.inFlightChunks();
    }

    @Override
    public Mantle getMantle() {
        return inWorld.getMantle();
    }
}
