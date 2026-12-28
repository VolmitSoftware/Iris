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
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.GenerationStoppedException;
import art.arcane.iris.generation.hydrology.engine.HydrologyPregeneration;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.WrongEngineBroException;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;

/**
 * The region of a view while it is generated: from the centre outwards, first the land of every chunk and then what
 * stands on it. Whatever is ready goes out as one part as soon as the view has read the part before.
 * <pre>
 * int magic, chunkX, chunkZ, minHeight; short height, chunks; int names, then each as UTF
 * per chunk: int place, plus {@link #COMPLETE} when it is more than land; int runs
 * per chunk: its runs, little endian, name &lt;&lt; 16 | y
 * </pre>
 */
final class StudioTerrain {
    static final int SIZE = 32;
    static final int GROUP = 8;
    static final int MAGIC = 0x49525032;
    static final int COMPLETE = 1 << 10;
    private static final int CHUNKS = SIZE * SIZE;
    private static final int GROUPS = SIZE / GROUP;
    /** Fewer chunks than this are not worth a picture. */
    private static final int LEAST = 16;
    private static final long LOOK_MILLIS = 50;
    private static final ExecutorService WORKERS = Executors.newCachedThreadPool(
            Thread.ofPlatform().name("Iris Studio chunks ", 0).daemon().factory());

    private final int cx;
    private final int cz;
    private final StudioJob job;
    private final StudioRegion.Tile[] tiles = new StudioRegion.Tile[CHUNKS];
    private final int[] left = new int[GROUPS * GROUPS];
    private final Map<Integer, StudioRegion.Tile> ready = new LinkedHashMap<>();
    private int complete;
    private int minHeight;
    private int height;
    private volatile Throwable failure;

    StudioTerrain(int cx, int cz, StudioJob job) {
        this.cx = cx;
        this.cz = cz;
        this.job = job;
        Arrays.fill(left, GROUP * GROUP);
    }

    /** Takes a group that an earlier world finished. */
    synchronized void put(StudioRegion.Square group) {
        minHeight = group.minHeight();
        height = group.height();
        for (int i = 0; i < group.tiles().length; i++) {
            finish((group.cx() - cx + i / GROUP) * SIZE + group.cz() - cz + i % GROUP, group.tiles()[i]);
        }
    }

    synchronized boolean missing() {
        return complete < CHUNKS;
    }

    synchronized boolean started() {
        return complete > 0;
    }

    /** Generates the chunks that are missing and shows them. Returns when the view has everything but the last part. */
    void generate(Engine engine, StudioPools pools, Keeper keeper) throws Exception {
        synchronized (this) {
            minHeight = engine.getMinHeight();
            height = engine.getTarget().getHeight();
        }
        List<Integer> order = new ArrayList<>(IntStream.range(0, CHUNKS).filter(place -> tiles[place] == null).boxed()
                .sorted(Comparator.comparing(StudioTerrain::rim).thenComparing(StudioTerrain::distance)).toList());
        int region = Math.floorDiv(cx, SIZE);
        int row = Math.floorDiv(cz, SIZE);
        MultiBurst.hydrology.raiseParallelism(Runtime.getRuntime().availableProcessors());
        try (HydrologyPregeneration rivers = engine.getComplex().getHydrologyRuntime().openPregeneration()) {
            rivers.bound(region, row, Math.floorDiv(cx + SIZE - 1, SIZE), Math.floorDiv(cz + SIZE - 1, SIZE));
            // A chunk that waited for the rivers itself could not be stopped.
            CompletableFuture<Void> near = rivers.demand(region, row, 1);
            CompletableFuture<Void> far = rivers.demand(region, row, 2);
            await(near);
            // The chunks of a town would all wait for the first of them to plan it.
            engine.prepareStructures(new ChunkArea(cx, cz, cx + SIZE - 1, cz + SIZE - 1), () -> !halted());
            Work work = new Work(engine, pools, keeper, order, far);
            List<CompletableFuture<Void>> workers = IntStream.range(0, Runtime.getRuntime().availableProcessors())
                    .mapToObj(ignored -> CompletableFuture.runAsync(work, WORKERS)).toList();
            try {
                show();
            } finally {
                CompletableFuture.allOf(workers.toArray(CompletableFuture[]::new)).join();
            }
        }
    }

    private void await(CompletableFuture<Void> plans) throws InterruptedException {
        while (!plans.isDone()) {
            job.check();
            try {
                plans.get(LOOK_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException planning) {
                // Look whether the view still waits.
            } catch (ExecutionException broken) {
                return; // The chunks meet the same failure and report it.
            }
        }
    }

    /** Sends all that is ready until nothing is left to generate. The caller ends the answer. */
    void show() throws IOException, InterruptedException {
        while (true) {
            job.awaitRead();
            Map<Integer, StudioRegion.Tile> part;
            boolean last;
            synchronized (this) {
                while (failure == null && complete < CHUNKS && ready.size() < LEAST) {
                    wait(LOOK_MILLIS);
                    job.check();
                }
                if (failure != null) {
                    throw new IOException("Failed to generate the region at " + cx + "," + cz, failure);
                }
                part = new LinkedHashMap<>(ready);
                ready.clear();
                last = complete == CHUNKS;
            }
            job.publish(out -> write(out, part));
            if (last) {
                return;
            }
            job.part();
        }
    }

    /** Sends what is there without waiting for more. */
    void preview() throws IOException, InterruptedException {
        job.awaitRead();
        Map<Integer, StudioRegion.Tile> part;
        synchronized (this) {
            part = new LinkedHashMap<>(ready);
            ready.clear();
        }
        job.publish(out -> write(out, part));
        job.part();
    }

    /** Whether the chunk looks at rivers that need plans of the second ring. */
    private static boolean rim(int place) {
        int x = place / SIZE;
        int z = place % SIZE;
        return x == 0 || z == 0 || x == SIZE - 1 || z == SIZE - 1;
    }

    private static int distance(int place) {
        int x = 2 * (place / SIZE) - SIZE + 1;
        int z = 2 * (place % SIZE) - SIZE + 1;
        return x * x + z * z;
    }

    private static int group(int place) {
        return place / SIZE / GROUP * GROUPS + place % SIZE / GROUP;
    }

    /** Returns whether this was the last chunk of its group. */
    private synchronized boolean finish(int place, StudioRegion.Tile tile) {
        ready.remove(place);
        ready.put(place | COMPLETE, tile);
        tiles[place] = tile;
        complete++;
        notifyAll();
        return --left[group(place)] == 0;
    }

    private synchronized void fail(Throwable thrown) {
        if (failure == null) {
            failure = thrown;
        }
        notifyAll();
    }

    private boolean halted() {
        return failure != null || job.stopped();
    }

    /** The finished group of a chunk, whose columns nobody else needs. */
    private synchronized StudioRegion.Square take(int place) {
        int x = place / SIZE / GROUP * GROUP;
        int z = place % SIZE / GROUP * GROUP;
        StudioRegion.Tile[] group = new StudioRegion.Tile[GROUP * GROUP];
        for (int i = 0; i < group.length; i++) {
            int member = (x + i / GROUP) * SIZE + z + i % GROUP;
            group[i] = tiles[member];
            tiles[member] = null;
        }
        return new StudioRegion.Square(cx + x, cz + z, minHeight, height, GROUP, group);
    }

    private void write(DataOutputStream out, Map<Integer, StudioRegion.Tile> part) throws IOException {
        Map<String, Integer> palette = new LinkedHashMap<>();
        List<int[]> ids = new ArrayList<>(part.size());
        long runs = 0;
        for (StudioRegion.Tile tile : part.values()) {
            int[] own = new int[tile.names().length];
            for (int i = 0; i < own.length; i++) {
                own[i] = palette.computeIfAbsent(tile.names()[i], name -> palette.size()) << 16;
            }
            ids.add(own);
            runs += tile.runs().length;
        }
        if (palette.size() > StudioRegion.MAX_PALETTE) {
            throw new IOException("Region palette overflow");
        }
        out.writeInt(MAGIC);
        out.writeInt(cx);
        out.writeInt(cz);
        out.writeInt(minHeight);
        out.writeShort(height);
        out.writeShort(part.size());
        out.writeInt(palette.size());
        for (String name : palette.keySet()) {
            out.writeUTF(name);
        }
        for (Map.Entry<Integer, StudioRegion.Tile> chunk : part.entrySet()) {
            out.writeInt(chunk.getKey());
            out.writeInt(chunk.getValue().runs().length);
        }
        out.write(bytes(part.values(), ids, Math.toIntExact(runs * Integer.BYTES)));
    }

    private static byte[] bytes(Collection<StudioRegion.Tile> tiles, List<int[]> ids, int length) {
        ByteBuffer bytes = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        int chunk = 0;
        for (StudioRegion.Tile tile : tiles) {
            int[] own = ids.get(chunk++);
            for (int run : tile.runs()) {
                bytes.putInt(own[run >>> 16] | run & 65535);
            }
        }
        return bytes.array();
    }

    interface Keeper {
        void keep(StudioRegion.Square group);
    }

    /** What the second pass needs of the first one. The context is null when the chunk has no content. */
    private record Land(ChunkContext context, StudioColumns columns) {
    }

    private record Step(int index, Land land) {
    }

    /** Runs on every worker at once. Each takes the next chunk until both passes are done. */
    private final class Work implements Runnable {
        private final Engine engine;
        private final StudioPools pools;
        private final Keeper keeper;
        private final List<Integer> order;
        private final CompletableFuture<Void> far;
        private final int inner;
        private final Land[] lands;
        private int land;
        private int content;

        private Work(Engine engine, StudioPools pools, Keeper keeper, List<Integer> order, CompletableFuture<Void> far) {
            this.engine = engine;
            this.pools = pools;
            this.keeper = keeper;
            this.order = order;
            this.far = far;
            inner = (int) order.stream().filter(place -> !rim(place)).count();
            lands = new Land[order.size()];
        }

        @Override
        public void run() {
            try {
                for (Step step = next(); step != null; step = next()) {
                    if (step.land() == null) {
                        land(step.index());
                    } else {
                        content(order.get(step.index()), step.land());
                    }
                }
            } catch (GenerationStoppedException stopped) {
                // Whoever stopped the job knows.
            } catch (Throwable thrown) {
                fail(thrown);
            }
        }

        /** Land comes first. What stands on it fills the time in which the rim waits for its rivers. */
        private Step next() throws InterruptedException {
            synchronized (StudioTerrain.this) {
                while (!halted()) {
                    if (land < inner || land < lands.length && far.isDone()) {
                        return new Step(land++, null);
                    }
                    if (content == lands.length) {
                        return null;
                    }
                    if (lands[content] != null) {
                        Step step = new Step(content, lands[content]);
                        lands[content++] = null;
                        return step;
                    }
                    StudioTerrain.this.wait(LOOK_MILLIS);
                }
                return null;
            }
        }

        private void land(int index) throws WrongEngineBroException {
            int place = order.get(index);
            SectionBuffer blocks = new SectionBuffer(height);
            ChunkContext context = engine.generateLand(cx + place / SIZE << 4, cz + place % SIZE << 4, blocks,
                    new StudioRegion.Unread<>(height), StudioTerrain.this::halted);
            StudioColumns columns = StudioColumns.of(blocks);
            StudioRegion.Tile tile = columns.named();
            synchronized (StudioTerrain.this) {
                lands[index] = new Land(context, columns);
                ready.put(place, tile);
                StudioTerrain.this.notifyAll();
            }
        }

        private void content(int place, Land land) throws Exception {
            SectionBuffer blocks = new SectionBuffer(height);
            land.columns().restore(blocks);
            if (land.context() != null) {
                engine.generateContent(land.context(), blocks, new StudioRegion.Unread<>(height));
            }
            pools.record(engine, cx + place / SIZE, cz + place % SIZE, blocks);
            if (finish(place, StudioColumns.of(blocks).named())) {
                keeper.keep(take(place));
            }
        }
    }
}
