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

package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Remembers the top cave pool fluid of every generated column, because a preview has no generation history to read.
 */
final class StudioPools {
    private static final int CHUNK_AREA = 256;

    private final Map<Chunk, Projection> columns = new ConcurrentHashMap<>();
    private final AtomicLong revision = new AtomicLong();

    /** Changes with every pool that a map could show. */
    long revision() {
        return revision.get();
    }

    void record(Engine engine, int chunkX, int chunkZ, Hunk<NativeBlockState> blocks) {
        IrisHydrology hydrology = engine.getDimension().getHydrology();
        if (hydrology == null || !hydrology.isEnabled() || hydrology.getDensity() <= 0) {
            return;
        }
        Projection fluids = new Projection();
        // The mantle does not visit cells in Y order, and one column can cross a deep and a shallow pool.
        int[] top = new int[CHUNK_AREA];
        engine.getMantle().getMantle().iterateChunk(chunkX, chunkZ,
                HydrologyCaveCell.class, (x, y, z, cell) -> {
                    if (cell == null || cell.action() != HydrologyCaveAction.POOL_SOURCE) {
                        return;
                    }
                    NativeBlockState block = blocks.get(x, y, z);
                    if (block != null && (block.isFluid() || block.isWaterLogged())) {
                        int i = z * 16 + x;
                        if (y < top[i]) {
                            return;
                        }
                        top[i] = y;
                        fluids.wet.set(i);
                        fluids.lava.set(i, !block.isWater() && !block.isWaterLogged());
                    }
                });
        put(new Chunk(chunkX, chunkZ), fluids);
    }

    private void put(Chunk key, Projection fluids) {
        Projection earlier = fluids.wet.isEmpty() ? columns.remove(key) : columns.put(key, fluids);
        if (!Objects.equals(earlier, fluids.wet.isEmpty() ? null : fluids)) {
            revision.incrementAndGet();
        }
    }

    /** Writes the pools of a square of chunks, so that {@link #read} can restore them without generating it. */
    void write(DataOutputStream out, int cx, int cz, int size) throws IOException {
        for (int x = cx; x < cx + size; x++) {
            for (int z = cz; z < cz + size; z++) {
                Projection fluids = columns.getOrDefault(new Chunk(x, z), new Projection());
                write(out, fluids.wet);
                write(out, fluids.lava);
            }
        }
    }

    void read(DataInputStream in, int cx, int cz, int size) throws IOException {
        Map<Chunk, Projection> found = new LinkedHashMap<>();
        for (int x = cx; x < cx + size; x++) {
            for (int z = cz; z < cz + size; z++) {
                found.put(new Chunk(x, z), new Projection(read(in), read(in)));
            }
        }
        found.forEach(this::put);
    }

    private static void write(DataOutputStream out, BitSet bits) throws IOException {
        long[] words = bits.toLongArray();
        out.writeByte(words.length);
        for (long word : words) {
            out.writeLong(word);
        }
    }

    private static BitSet read(DataInputStream in) throws IOException {
        long[] words = new long[in.readUnsignedByte()];
        for (int i = 0; i < words.length; i++) {
            words[i] = in.readLong();
        }
        return BitSet.valueOf(words);
    }

    Projection project(int centerX, int centerZ, int size, double step) {
        Projection pixels = new Projection();
        double span = size * step;
        double left = centerX - span / 2;
        double top = centerZ - span / 2;
        columns.forEach((chunk, fluids) -> {
            double x = chunk.x * 16 - left;
            double z = chunk.z * 16 - top;
            if (x < span && z < span && x + 16 > 0 && z + 16 > 0) {
                fluids.draw(x, z, size, step, pixels);
            }
        });
        return pixels;
    }

    private record Chunk(int x, int z) {
    }

    record Projection(BitSet wet, BitSet lava) {
        Projection() {
            this(new BitSet(), new BitSet());
        }

        private void draw(double x, double z, int size, double step, Projection pixels) {
            for (int bit = wet.nextSetBit(0); bit >= 0; bit = wet.nextSetBit(bit + 1)) {
                double u = x + bit % 16;
                double v = z + bit / 16;
                // Zoomed out, blocks share a pixel; zoomed in, a pixel belongs to the block its sample falls in.
                int x0 = (int) (step >= 1 ? Math.floor(u / step) : Math.ceil(u / step));
                int z0 = (int) (step >= 1 ? Math.floor(v / step) : Math.ceil(v / step));
                int x1 = step >= 1 ? x0 + 1 : (int) Math.ceil((u + 1) / step);
                int z1 = step >= 1 ? z0 + 1 : (int) Math.ceil((v + 1) / step);
                if (x1 <= 0 || x0 >= size) {
                    continue;
                }
                for (int row = Math.max(0, z0); row < Math.min(size, z1); row++) {
                    int from = row * size + Math.max(0, x0);
                    int to = row * size + Math.min(size, x1);
                    pixels.wet.set(from, to);
                    // Lava wins a shared pixel, so the hazard stays visible.
                    if (lava.get(bit)) {
                        pixels.lava.set(from, to);
                    }
                }
            }
        }
    }
}
