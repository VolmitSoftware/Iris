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

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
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

    static void write(Engine engine, int x, int z, int size, Path file, StudioPools pools) throws IOException {
        if (size != 32 && size != 8 && size != 4) {
            throw new IllegalArgumentException("Invalid chunk width");
        }
        int cx = Math.floorDiv(x, size) * size;
        int cz = Math.floorDiv(z, size) * size;
        int height = engine.getTarget().getHeight();
        int count = size * size;
        AtomicInteger done = new AtomicInteger();
        Tile[] tiles = IntStream.range(0, count).parallel().mapToObj(i -> {
            RealPackProbeSupport.GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, cx + i / size, cz + i % size);
            pools.record(engine, chunk);
            Tile tile = tile(chunk, height);
            int progress = done.incrementAndGet();
            if (progress % size == 0) {
                System.out.println("STUDIO_PROGRESS Generated " + progress + " of " + count + " chunks");
            }
            return tile;
        }).toArray(Tile[]::new);
        Map<String, Integer> palette = new LinkedHashMap<>();
        for (Tile tile : tiles) {
            for (String key : tile.names) {
                palette.computeIfAbsent(key, name -> palette.size());
            }
        }
        if (palette.size() > MAX_PALETTE) {
            throw new IOException("Region palette overflow");
        }
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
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
