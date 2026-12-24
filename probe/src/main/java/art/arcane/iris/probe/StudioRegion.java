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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * Generates an aligned square of chunks and stores every column as vertical runs of one block.
 */
final class StudioRegion {
    private static final int MAGIC = 0x49525331;
    private static final int INITIAL_RUNS = 256 * 16;
    private static final int MAX_PALETTE = 65535;

    private StudioRegion() {
    }

    /** The chunk at the corner of the square that holds {@code chunk}. */
    static int corner(int chunk, int size) {
        if (size != 32 && size != 8 && size != 4) {
            throw new IllegalArgumentException("Invalid chunk width");
        }
        return Math.floorDiv(chunk, size) * size;
    }

    static byte[] generate(Engine engine, int cx, int cz, int size, StudioPools pools, BooleanSupplier stopped,
                           Consumer<String> progress) throws IOException {
        int height = engine.getTarget().getHeight();
        int count = size * size;
        AtomicInteger done = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Tile[] tiles = IntStream.range(0, count).parallel().mapToObj(i -> {
            if (stopped.getAsBoolean() || failure.get() != null) {
                return null;
            }
            try {
                RealPackProbeSupport.GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, cx + i / size, cz + i % size);
                pools.record(engine, chunk);
                Tile tile = tile(chunk, height);
                int finished = done.incrementAndGet();
                if (finished % size == 0) {
                    progress.accept("Generated " + finished + " of " + count + " chunks");
                }
                return tile;
            } catch (RuntimeException | Error thrown) {
                // A stream that throws leaves its other chunks running, and they need an open engine.
                failure.compareAndSet(null, thrown);
                return null;
            }
        }).toArray(Tile[]::new);
        if (stopped.getAsBoolean()) {
            throw new CancellationException("Region stopped");
        }
        if (failure.get() instanceof Error error) {
            throw error;
        }
        if (failure.get() instanceof RuntimeException exception) {
            throw exception;
        }
        Map<String, Integer> palette = new LinkedHashMap<>();
        for (Tile tile : tiles) {
            for (String key : tile.names) {
                palette.computeIfAbsent(key, name -> palette.size());
            }
        }
        if (palette.size() > MAX_PALETTE) {
            throw new IOException("Region palette overflow");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            out.writeInt(cx);
            out.writeInt(cz);
            out.writeInt(engine.getMinHeight());
            out.writeShort(height);
            out.writeShort(size);
            out.writeInt(palette.size());
            for (String key : palette.keySet()) {
                out.writeUTF(key);
            }
            // Chunk X then Z, inside that local X then Z; every column starts with a run at 0.
            for (Tile tile : tiles) {
                int[] ids = Arrays.stream(tile.names).mapToInt(palette::get).toArray();
                for (int run : tile.runs) {
                    out.writeInt(Integer.reverseBytes((ids[run >>> 16] << 16) | (run & 65535)));
                }
            }
        }
        return bytes.toByteArray();
    }

    private static Tile tile(RealPackProbeSupport.GeneratedChunk chunk, int height) {
        int[] runs = new int[INITIAL_RUNS];
        int next = 0;
        Map<String, Integer> names = new LinkedHashMap<>();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                NativeBlockState last = null;
                String previous = null;
                for (int y = 0; y < height; y++) {
                    NativeBlockState state = chunk.blocks().get(dx, y, dz);
                    if (y != 0 && state == last) {
                        continue;
                    }
                    last = state;
                    String key = state == null ? "minecraft:air" : state.key();
                    if (key.equals(previous)) {
                        continue;
                    }
                    previous = key;
                    int index = names.computeIfAbsent(key, name -> names.size());
                    if (next == runs.length) {
                        runs = Arrays.copyOf(runs, next * 2);
                    }
                    runs[next++] = (index << 16) | y;
                }
            }
        }
        return new Tile(names.keySet().toArray(String[]::new), Arrays.copyOf(runs, next));
    }

    private record Tile(String[] names, int[] runs) {
    }
}
