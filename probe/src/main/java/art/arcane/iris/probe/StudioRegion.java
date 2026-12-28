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

import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.WrongEngineBroException;
import art.arcane.volmlib.util.hunk.Hunk;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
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
 * Generates a square of chunks and stores every column as vertical runs of one block.
 */
final class StudioRegion {
    private static final int MAGIC = 0x49525331;
    static final int MAX_PALETTE = 65535;

    private StudioRegion() {
    }

    /** The chunk at the corner of the square from {@code chunk}. A region can start halfway through a region file. */
    static int corner(int chunk, int size) {
        if (size != 32 && size != 8 && size != 4) {
            throw new IllegalArgumentException("Invalid chunk width");
        }
        int step = Math.min(size, 16);
        return Math.floorDiv(chunk, step) * step;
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
                int chunkX = cx + i / size;
                int chunkZ = cz + i % size;
                SectionBuffer blocks = new SectionBuffer(height);
                engine.generate(chunkX << 4, chunkZ << 4, blocks, new Unread<>(height), false);
                pools.record(engine, chunkX, chunkZ, blocks);
                Tile tile = StudioColumns.of(blocks).named();
                int finished = done.incrementAndGet();
                if (finished % size == 0) {
                    progress.accept("Generated " + finished + " of " + count + " chunks");
                }
                return tile;
            } catch (WrongEngineBroException | RuntimeException | Error thrown) {
                // A stream that throws leaves its other chunks running, and they need an open engine.
                failure.compareAndSet(null, thrown);
                return null;
            }
        }).toArray(Tile[]::new);
        if (stopped.getAsBoolean()) {
            throw new CancellationException("Region stopped");
        }
        if (failure.get() != null) {
            throw new IOException("Failed to generate the region at " + cx + "," + cz, failure.get());
        }
        return encode(cx, cz, engine.getMinHeight(), height, size, tiles);
    }

    static byte[] encode(int cx, int cz, int minHeight, int height, int size, Tile[] tiles) throws IOException {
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
            out.writeInt(minHeight);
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

    /** Reads what {@link #encode} wrote. Every chunk gets the names of the whole square. */
    static Square decode(byte[] bytes) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(bytes);
        if (in.getInt() != MAGIC) {
            throw new IOException("Not a region");
        }
        int cx = in.getInt();
        int cz = in.getInt();
        int minHeight = in.getInt();
        int height = in.getShort();
        int size = in.getShort();
        String[] names = new String[in.getInt()];
        for (int i = 0; i < names.length; i++) {
            byte[] name = new byte[Short.toUnsignedInt(in.getShort())];
            in.get(name);
            names[i] = new String(name, StandardCharsets.UTF_8);
        }
        int[] runs = new int[in.remaining() / Integer.BYTES];
        in.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(runs);
        Tile[] tiles = new Tile[size * size];
        int column = 0;
        int start = 0;
        for (int i = 1; i <= runs.length; i++) {
            if ((i == runs.length || (runs[i] & 65535) == 0) && ++column % 256 == 0) {
                tiles[column / 256 - 1] = new Tile(names, Arrays.copyOfRange(runs, start, i));
                start = i;
            }
        }
        if (column != tiles.length * 256) {
            throw new IOException("Incomplete region");
        }
        return new Square(cx, cz, minHeight, height, size, tiles);
    }

    record Square(int cx, int cz, int minHeight, int height, int size, Tile[] tiles) {
    }

    record Tile(String[] names, int[] runs) {
    }

    /** Takes the biomes of a chunk, which no volume shows. */
    record Unread<T>(int height) implements Hunk<T> {
        @Override
        public void setRaw(int x, int y, int z, T value) {
        }

        @Override
        public void set(int x1, int y1, int z1, int x2, int y2, int z2, T value) {
        }

        @Override
        public T getRaw(int x, int y, int z) {
            return null;
        }

        @Override
        public int getWidth() {
            return 16;
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public int getDepth() {
            return 16;
        }
    }
}
