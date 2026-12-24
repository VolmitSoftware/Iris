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

package art.arcane.iris.testsupport;

import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A mantle that keeps real chunks in memory, for any number of threads. */
public final class MantleChunks {
    private final int sections;
    private final Map<Long, MantleChunk<Matter>> chunks = new ConcurrentHashMap<>();
    private final Mantle<Matter> mantle;

    @SuppressWarnings("unchecked")
    public MantleChunks(int worldHeight) {
        IrisMatterSupport.ensureRegistered();
        this.sections = worldHeight >> 4;
        this.mantle = mock(Mantle.class);
        when(mantle.getWorldHeight()).thenReturn(worldHeight);
        when(mantle.getChunk(anyInt(), anyInt())).thenAnswer(call -> chunk(call.getArgument(0), call.getArgument(1)));
        when(mantle.useChunk(anyInt(), anyInt())).thenAnswer(call -> chunk(call.getArgument(0), call.getArgument(1)).use());
    }

    public Mantle<Matter> mantle() {
        return mantle;
    }

    /** What is stored at a block, with y counted from the bottom of the world; null when nothing is. */
    public <T> T at(int x, int y, int z, Class<T> type) {
        MantleChunk<Matter> chunk = chunk(x >> 4, z >> 4);
        if (!chunk.exists(y >> 4) || !chunk.get(y >> 4).hasSlice(type)) {
            return null;
        }
        return chunk.get(y >> 4).<T>getSlice(type).get(x & 15, y & 15, z & 15);
    }

    public <T> void set(int x, int y, int z, Class<T> type, T value) {
        chunk(x >> 4, z >> 4).getOrCreate(y >> 4).<T>slice(type).set(x & 15, y & 15, z & 15, value);
    }

    private MantleChunk<Matter> chunk(int x, int z) {
        return chunks.computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, key -> new MantleChunk<>(sections, x, z,
                IrisEngineMantle.createRuntimeDataAdapter(mock(IrisData.class)), MantleHooks.NONE));
    }
}
