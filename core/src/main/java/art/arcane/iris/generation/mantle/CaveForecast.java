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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What caves and water caves will leave open under the ground, worked out chunk by chunk before the chunks exist. It keeps
 * every chunk it was asked for, so use one per plan.
 */
public final class CaveForecast {
    /** How deep under the ground openings are told apart, in blocks. */
    public static final int DEPTH = 32;
    private static final int CHUNK = 16;
    private static final int RECENT_CHUNKS = 2_048;

    private final Engine engine;
    private final ChunkCarver carver;
    private final ConcurrentClockCache<int[]> recent;
    private final ConcurrentHashMap<Long, int[]> kept = new ConcurrentHashMap<>();
    /** The openings down to the bottom of the world, of the few chunks where something that lies deep asks for a cave. */
    private final ConcurrentHashMap<Long, int[]> deep = new ConcurrentHashMap<>();

    public CaveForecast(Engine engine) {
        this(engine, new Carving(engine), new ConcurrentClockCache<>(RECENT_CHUNKS));
    }

    CaveForecast(Engine engine, ChunkCarver carver, ConcurrentClockCache<int[]> recent) {
        this.engine = engine;
        this.carver = carver;
        this.recent = recent;
    }

    /** One for another plan, which shares the chunks worked out lately with this one. */
    public CaveForecast forPlan() {
        return new CaveForecast(engine, carver, recent);
    }

    /** The openings of a column: bit 0 is the ground block, bit 1 the one below it. */
    private int openings(int x, int z) {
        IrisComplex complex = complex();
        return complex == null ? 0 : openings(complex, key(x >> 4, z >> 4))[column(x, z)];
    }

    /** Null while no caves can be worked out. */
    private IrisComplex complex() {
        IrisComplex complex = engine.getComplex();
        if (engine.getMantle() == null || complex == null) {
            return null;
        }
        if (complex.isPlatformMainThread()) {
            ProvisionalSampling.mark();
            return null;
        }
        return complex;
    }

    /** Whether a cave or grotto has the block {@code under} blocks below the ground, however deep that is. */
    public boolean isOpen(int x, int z, int under) {
        if (under < DEPTH) {
            return (openings(x, z) >>> under & 1) != 0;
        }
        IrisComplex complex = complex();
        int words = Math.ceilDiv(engine.getHeight(), DEPTH);
        if (complex == null || under >= words * DEPTH) {
            return false;
        }
        long chunk = key(x >> 4, z >> 4);
        int[] openings = deep.get(chunk);
        if (openings == null) {
            long revision = ProvisionalSampling.revision();
            openings = carver.openings(complex, x >> 4, z >> 4, words * DEPTH);
            if (ProvisionalSampling.revision() == revision) {
                deep.put(chunk, openings);
            }
        }
        return (openings[column(x, z) * words + under / DEPTH] >>> under & 1) != 0;
    }

    /** Whether a cave or grotto comes out at the column, so that its ground block is missing. */
    public boolean isMouth(int x, int z) {
        return (openings(x, z) & 1) != 0;
    }

    /** How many open blocks follow each other from {@code under} blocks below the ground, or from at most {@code roof} - 1 further down; 0 on firm ground. */
    public int hole(int x, int z, int under, int roof) {
        int open = under >= DEPTH ? 0 : openings(x, z) >>> under;
        return (open & (1 << roof) - 1) == 0 ? 0 : Integer.numberOfTrailingZeros(~(open >>> Integer.numberOfTrailingZeros(open)));
    }

    /** Works out the chunks of the columns together, which are asked for next. Each column is an x in the upper half and a z in the lower. */
    public void prepare(LongCollection columns) {
        IrisComplex complex = engine.getComplex();
        if (engine.getMantle() == null || complex == null) {
            return;
        }
        LongOpenHashSet asked = new LongOpenHashSet();
        List<Runnable> unknown = new ArrayList<>();
        for (LongIterator iterator = columns.iterator(); iterator.hasNext(); ) {
            long column = iterator.nextLong();
            long chunk = key((int) (column >> 32) >> 4, (int) column >> 4);
            if (asked.add(chunk) && known(chunk) == null) {
                unknown.add(() -> openings(complex, chunk));
            }
        }
        WorkAhead.find(engine, unknown);
    }

    private int[] openings(IrisComplex complex, long chunk) {
        int[] openings = known(chunk);
        if (openings == null) {
            long revision = ProvisionalSampling.revision();
            openings = carver.openings(complex, (int) (chunk >> 32), (int) chunk, DEPTH);
            if (ProvisionalSampling.revision() == revision) {
                kept.put(chunk, openings);
                recent.putIfAbsent(chunk, openings);
            }
        }
        return openings;
    }

    private int[] known(long chunk) {
        int[] openings = kept.get(chunk);
        if (openings == null) {
            openings = recent.get(chunk);
            if (openings != null) {
                kept.put(chunk, openings);
            }
        }
        return openings;
    }

    private static int column(int x, int z) {
        return (x & CHUNK - 1) << 4 | z & CHUNK - 1;
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    /** Works out the {@link #openings openings} of all columns of a chunk, by x and then z. A column takes one number for every {@link #DEPTH} of its {@code depth} blocks. */
    @FunctionalInterface
    interface ChunkCarver {
        int[] openings(IrisComplex complex, int chunkX, int chunkZ, int depth);
    }

    /** Carves the chunk into a copy that is thrown away. */
    private record Carving(Engine engine) implements ChunkCarver {
        @Override
        public int[] openings(IrisComplex complex, int chunkX, int chunkZ, int depth) {
            EngineMantle mantle = engine.getMantle();
            int blockX = chunkX << 4;
            int blockZ = chunkZ << 4;
            IrisContext current = IrisContext.get();
            long session = current == null ? 0L : current.getGenerationSessionId();
            ChunkContext context = new ChunkContext(blockX, blockZ, complex, session, false, ChunkContext.PrefillPlan.NONE, null);
            MantleChunk<Matter> chunk = new MantleChunk<>(engine.getHeight() + CHUNK - 1 >> 4, chunkX, chunkZ,
                    IrisEngineMantle.createRuntimeDataAdapter(engine.getData()), MantleHooks.NONE);
            MantleComponent caves = mantle.getRegisteredComponents().get(ReservedFlag.CARVED);
            try (IrisContext.Scope contextScope = IrisContext.open(engine, session, context);
                 MantleWriter writer = MantleWriter.around(mantle, mantle.getMantle(), chunk, chunkX, chunkZ, 0)) {
                if (caves != null && caves.isEnabled()) {
                    caves.generateLayer(writer, chunkX, chunkZ, context);
                }
                MantleHydrologyComponent.writeWaterCaves(writer, complex, complex.getHydrologyRuntime(), chunkX, chunkZ);
                int words = depth / DEPTH;
                int[] openings = new int[CHUNK * CHUNK * words];
                for (int column = 0; column < CHUNK * CHUNK; column++) {
                    int x = blockX + (column >> 4);
                    int z = blockZ + (column & CHUNK - 1);
                    int ground = Engine.hostHeight(engine, x, z, true);
                    for (int under = 0; under < depth && ground - under > 0; under++) {
                        if (TerrainMatterView.getComposedCavern(chunk, x, ground - under, z) != null || complex.isTerrain3DOpening(x, ground - under, z)) {
                            openings[column * words + under / DEPTH] |= 1 << under;
                        }
                    }
                }
                return openings;
            }
        }
    }
}
