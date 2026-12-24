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

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Represents something that is capable of generating in chunks or regions, or both
 */
public interface PregeneratorMethod {
    /**
     * This is called before any generate methods are called. Setup your generator here
     */
    void init();

    /**
     * This is called when everything is submitted and nobody stopped the pregenerator. Wait here until all of it is done,
     * generation stands still, or {@code stopped} is true. A stop also interrupts this thread
     */
    default void finish(BooleanSupplier stopped) {
    }

    /**
     * This is called after the pregenerator is done or stopped. Save your work and stop threads
     */
    void close();

    /**
     * This is called every X amount of chunks or regions. Save work,
     * but no need to save all of it. At the end, close() will still be called.
     */
    void save();

    /**
     * Return true if regions can be generated
     *
     * @param x the x region
     * @param z the z region
     * @return true if they can be
     */
    boolean supportsRegions(int x, int z, PregenListener listener);

    /**
     * Return the name of the method being used
     *
     * @param x the x region
     * @param z the z region
     * @return the name
     */
    String getMethod(int x, int z);

    default boolean isAsyncChunkMode() {
        return false;
    }

    /**
     * Called to generate a region. Execute sync, if multicore internally, wait
     * for the task to complete
     *
     * @param x        the x
     * @param z        the z
     * @param listener signal chunks generating & generated. Parallel capable.
     */
    void generateRegion(int x, int z, PregenListener listener);

    /**
     * Called to generate a chunk. You can go async so long as save will wait on the threads to finish
     *
     * @param x the x
     * @param z the z
     */
    void generateChunk(int x, int z, PregenListener listener);

    default void onRegionBounds(int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
    }

    default void onChunkGenerationFailed(int chunkX, int chunkZ, Throwable failure) {
    }

    /** Prepares regions whose chunks are asked for next, the nearest first. Those that are not {@link #isPrepared prepared} yet come again. */
    default void onRegionsAhead(List<long[]> regions) {
    }

    /** Whether nothing the region was announced for is still being worked out. */
    default boolean isPrepared(int regionX, int regionZ) {
        return true;
    }

    default void onRegionSubmitted(int regionX, int regionZ) {
    }

    default int inFlightChunks() {
        return 0;
    }

    Mantle getMantle();
}
