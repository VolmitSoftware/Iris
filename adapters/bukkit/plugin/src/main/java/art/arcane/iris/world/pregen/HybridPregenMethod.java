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
import art.arcane.volmlib.util.matter.Matter;
import org.bukkit.World;

import java.util.List;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.world.ServerShutdownState;
import java.util.function.Supplier;

public class HybridPregenMethod implements PregeneratorMethod {
    private final PregeneratorMethod inWorld;

    public HybridPregenMethod(World world, int threads, ServerShutdownState serverShutdown, Supplier<INMSBinding> nativeBinding) {
        this(new AsyncOrMedievalPregenMethod(world, threads, serverShutdown, nativeBinding));
    }

    private HybridPregenMethod(PregeneratorMethod inWorld) {
        this.inWorld = inWorld;
    }

    public static HybridPregenMethod strictSerial(World world, ServerShutdownState serverShutdown,
                                                  Supplier<INMSBinding> nativeBinding) {
        return new HybridPregenMethod(AsyncOrMedievalPregenMethod.strictSerial(world, serverShutdown, nativeBinding));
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
    public void onRegionSubmitted(int regionX, int regionZ) {
        inWorld.onRegionSubmitted(regionX, regionZ);
    }

    @Override
    public void reclaimMemory() {
        inWorld.reclaimMemory();
    }

    @Override
    public int inFlightChunks() {
        return inWorld.inFlightChunks();
    }

    @Override
    public Mantle<Matter> getMantle() {
        return inWorld.getMantle();
    }
}
