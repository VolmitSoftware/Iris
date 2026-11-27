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

package art.arcane.iris.studio.map.blocks;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.Int2ByteMap;
import it.unimi.dsi.fastutil.ints.Int2ByteMaps;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntBinaryOperator;
import java.util.function.UnaryOperator;

/**
 * The tops of chunks generated for the studio alone: each chunk runs through the world's own stages into memory, so its
 * columns hold what the world would, trees and structures included, and nothing is placed in the world. Generating
 * plans the chunk's surroundings in the world's mantle, as generating it in the world would. A chunk is generated once
 * and its top kept; asked for from several bridge threads at once. A tile's chunks are generated side by side on threads
 * of their own, which end once the studio has asked for none for a while.
 */
final class GeneratedChunks implements ColumnTops {
    private static final int CHUNK_SHIFT = 4;
    private static final int BLOCKS_ACROSS = 1 << CHUNK_SHIFT;
    private static final int CHUNK_MASK = BLOCKS_ACROSS - 1;
    private static final int RINGED_ACROSS = BLOCKS_ACROSS + 2;
    // Retracing serves a tile a block a pixel, the finest there is.
    private static final double RETRACE_PRIORITY_STEP = 1D;
    private static final BooleanSupplier NEVER_CANCELLED = () -> false;
    private static final int UNKNOWN_HEIGHT = Integer.MIN_VALUE;
    // A chunk's top is about 5 KB, and each block raised over its ground adds a height and a shared key. A view with
    // blocks out to the horizon holds tens of thousands of chunks.
    private static final int CHUNK_TOP_BYTES = 5 * 1024;
    private static final int RAISED_BLOCK_BYTES = Short.BYTES + Integer.BYTES;
    // Its place, a shared key, the sides it shows and its light.
    private static final int VISIBLE_BLOCK_BYTES = Integer.BYTES + Integer.BYTES + Byte.BYTES + Byte.BYTES;
    // Its bottom, its top, a shared key and its top's light and occlusion.
    private static final int RUN_BYTES = Short.BYTES + Short.BYTES + Integer.BYTES + Byte.BYTES + Byte.BYTES;
    private static final long MOST_BYTES_KEPT = 512L * 1024 * 1024;
    // Half the cores, as the bridge does, so a studio filling its view leaves the server room to run.
    private static final int GENERATING_THREADS = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
    private static final long IDLE_THREAD_SECONDS = 30;
    private static final long CANCEL_CHECK_MILLIS = 250;
    // A hollow winding back and forth across chunk edges takes a round a crossing; past this many the rest stays closed.
    private static final int MOST_REACHING_ROUNDS = 8;
    private static final ThreadPoolExecutor GENERATORS = idleEndingThreads();

    private final Engine engine;
    private final LoadingCache<Long, ChunkTop> tops;
    private final Map<String, NativeBlockState> seenByKey = new ConcurrentHashMap<>();

    GeneratedChunks(Engine engine) {
        this.engine = engine;
        this.tops = Caffeine.newBuilder()
                .maximumWeight(MOST_BYTES_KEPT)
                .weigher((Long key, ChunkTop top) -> top.bytes())
                .build(this::generate);
    }

    @Override
    public ColumnTop at(int worldX, int worldZ) {
        ChunkTop chunk = tops.get(keyOf(worldX >> CHUNK_SHIFT, worldZ >> CHUNK_SHIFT));
        return chunk.columns[(worldZ & CHUNK_MASK) * BLOCKS_ACROSS + (worldX & CHUNK_MASK)];
    }

    // The tile reads each of its columns as soon as its chunk is generated, so it holds them whatever the cache lets go
    // of meanwhile. A tile with several columns to a chunk keeps the chunk for the finer tiles that follow; a coarser one
    // reads one column of each chunk and keeps none, as thousands of them would only push the near ground out. A chunk
    // that fails to generate is left for at() to fail on.
    @Override
    public ColumnTops prepared(TileGrid grid) {
        boolean keepsChunks = grid.step() < BLOCKS_ACROSS;
        int runLevel = runLevelOf(grid.step());
        Long2ObjectMap<LongList> columnsByChunk = columnsByChunkOf(grid);
        Map<Long, ColumnSample> found = new ConcurrentHashMap<>();
        Map<Long, ChunkTop> chunks = new ConcurrentHashMap<>();
        List<Future<?>> generating = new ArrayList<>();
        for (Long2ObjectMap.Entry<LongList> chunk : columnsByChunk.long2ObjectEntrySet()) {
            long key = chunk.getLongKey();
            ChunkTop known = tops.getIfPresent(key);
            if (known != null) {
                read(key, known, keepsChunks, runLevel, chunk.getValue(), found, chunks);
                continue;
            }
            Runnable generation = () -> {
                if (!grid.cancelled().getAsBoolean()) {
                    read(key, keepsChunks ? tops.get(key) : topWithoutKeeping(key), keepsChunks, runLevel, chunk.getValue(), found, chunks);
                }
            };
            ChunkTask task = new ChunkTask(generation, grid.step());
            GENERATORS.execute(task);
            generating.add(task);
        }
        if (showsBlocksOneByOne(grid)) {
            for (long key : neighboursAround(columnsByChunk.keySet())) {
                generating.add(generateBeside(key, grid, chunks));
            }
        }
        try {
            for (Future<?> task : generating) {
                awaitUnlessCancelled(task, grid.cancelled());
            }
        } catch (CancellationException cancelled) {
            generating.forEach(task -> task.cancel(false));
            throw cancelled;
        }
        return new PreparedTile(found, chunks);
    }

    // A tile's blocks show their faces on its edge against what the chunks beside it really hold, so the tile is the same
    // whichever of its neighbours were generated first. Those chunks are the next tiles' anyway.
    private static boolean showsBlocksOneByOne(TileGrid grid) {
        return grid.step() <= 1D;
    }

    private Future<?> generateBeside(long key, TileGrid grid, Map<Long, ChunkTop> chunks) {
        ChunkTop known = tops.getIfPresent(key);
        if (known != null) {
            chunks.put(key, known);
            return CompletableFuture.completedFuture(null);
        }
        ChunkTask task = new ChunkTask(() -> {
            if (!grid.cancelled().getAsBoolean()) {
                chunks.put(key, tops.get(key));
            }
        }, grid.step());
        GENERATORS.execute(task);
        return task;
    }

    private static LongSet neighboursAround(LongSet chunks) {
        LongSet around = new LongOpenHashSet();
        for (long key : chunks) {
            int chunkX = (int) (key >> Integer.SIZE);
            int chunkZ = (int) key;
            for (int side = ChunkBorders.NORTH; side <= ChunkBorders.EAST; side++) {
                long beside = keyOf(chunkX + VisibleBlocks.SIDES[side][0], chunkZ + VisibleBlocks.SIDES[side][2]);
                if (!chunks.contains(beside)) {
                    around.add(beside);
                }
            }
        }
        return around;
    }

    // A tile a block a column has no runs; a coarser one has those of its columns' areas, or of the largest a chunk has.
    private static int runLevelOf(double blocksPerColumn) {
        int level = (int) Math.round(Math.log(blocksPerColumn) / Math.log(2));
        return blocksPerColumn < 2D ? 0 : Math.min(level, ColumnRuns.MOST_LEVEL);
    }

    /** One column of a tile as read from its chunk: its top, and the runs of the area it stands for, if any. */
    private record ColumnSample(ColumnTop top, AreaRuns runs) {
    }

    /** A tile's columns, and the chunks it keeps, read as its chunks were generated. */
    private final class PreparedTile implements ColumnTops {
        private final Map<Long, ColumnSample> columns;
        private final Map<Long, ChunkTop> chunks;

        PreparedTile(Map<Long, ColumnSample> columns, Map<Long, ChunkTop> chunks) {
            this.columns = columns;
            this.chunks = chunks;
        }

        @Override
        public ColumnTop at(int worldX, int worldZ) {
            ColumnSample column = columns.get(keyOf(worldX, worldZ));
            return column != null ? column.top() : GeneratedChunks.this.at(worldX, worldZ);
        }

        @Override
        public AreaRuns runsAt(int worldX, int worldZ) {
            ColumnSample column = columns.get(keyOf(worldX, worldZ));
            return column == null ? null : column.runs();
        }

        @Override
        public TileVoxels voxelsIn(int minX, int minZ, int size) {
            int minChunkX = minX >> CHUNK_SHIFT;
            int minChunkZ = minZ >> CHUNK_SHIFT;
            int maxChunkX = (minX + size - 1) >> CHUNK_SHIFT;
            int maxChunkZ = (minZ + size - 1) >> CHUNK_SHIFT;
            reachHollowsAcrossEdges(minChunkX - 1, minChunkZ - 1, maxChunkX + 1, maxChunkZ + 1);
            TileVoxelsBuilder voxels = new TileVoxelsBuilder(minX, minZ, size);
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                    ChunkTop chunk = chunkAt(chunkX, chunkZ);
                    voxels.addVisible(chunk.visible(), chunkX << CHUNK_SHIFT, chunkZ << CHUNK_SHIFT);
                    addFacesAgainstNeighbours(voxels, chunk, chunkX, chunkZ);
                }
            }
            return voxels.build();
        }

        // A chunk traces the sky's open air within itself, so a hollow whose only way out crosses its edge, such as a
        // pit dug under an overhang, seems closed off. Each chunk such a hollow leads into is traced again from where the
        // open air beside it touches the hollow, until none is left; the hollows it opens can lead on into the next.
        // A round traces its chunks side by side from what the chunks beside them held when it began.
        private void reachHollowsAcrossEdges(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
            for (int round = 0; round < MOST_REACHING_ROUNDS; round++) {
                Long2ObjectMap<Int2ByteMap> seeds = new Long2ObjectOpenHashMap<>();
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                        Int2ByteMap reached = newlyReachedFromNeighbours(chunkX, chunkZ);
                        if (reached != null) {
                            seeds.put(keyOf(chunkX, chunkZ), reached);
                        }
                    }
                }
                if (seeds.isEmpty()) {
                    return;
                }
                retraceAll(seeds);
            }
        }

        // Null when the chunk was already traced from every cell its neighbours' open air reaches, at least as bright.
        private Int2ByteMap newlyReachedFromNeighbours(int chunkX, int chunkZ) {
            ChunkTop chunk = knownChunk(keyOf(chunkX, chunkZ));
            if (chunk == null) {
                return null;
            }
            Int2ByteMap reached = new Int2ByteOpenHashMap();
            for (int side = ChunkBorders.NORTH; side <= ChunkBorders.EAST; side++) {
                ChunkTop beside = knownChunk(keyOf(chunkX + VisibleBlocks.SIDES[side][0], chunkZ + VisibleBlocks.SIDES[side][2]));
                if (beside != null) {
                    keepBrightest(reached, chunk.visible().borders().reachedFrom(beside.visible().borders(), side));
                }
            }
            if (isAlreadyTracedFrom(chunk, reached)) {
                return null;
            }
            keepBrightest(reached, chunk.reachedBeside());
            return reached;
        }

        private static boolean isAlreadyTracedFrom(ChunkTop chunk, Int2ByteMap reached) {
            Int2ByteMap traced = chunk.reachedBeside();
            for (Int2ByteMap.Entry cell : reached.int2ByteEntrySet()) {
                if (!traced.containsKey(cell.getIntKey()) || traced.get(cell.getIntKey()) < cell.getByteValue()) {
                    return false;
                }
            }
            return true;
        }

        private void retraceAll(Long2ObjectMap<Int2ByteMap> seeds) {
            List<Future<?>> retracing = new ArrayList<>(seeds.size());
            for (Long2ObjectMap.Entry<Int2ByteMap> seed : seeds.long2ObjectEntrySet()) {
                long key = seed.getLongKey();
                ChunkTask task = new ChunkTask(() -> {
                    ChunkTop retraced = generateUnchecked(key, seed.getValue());
                    chunks.put(key, retraced);
                    tops.put(key, retraced);
                }, RETRACE_PRIORITY_STEP);
                GENERATORS.execute(task);
                retracing.add(task);
            }
            for (Future<?> task : retracing) {
                awaitUnlessCancelled(task, NEVER_CANCELLED);
            }
        }

        // A cell on a chunk's corner touches two chunks beside it, and takes the brighter light.
        private static void keepBrightest(Int2ByteMap into, Int2ByteMap lights) {
            for (Int2ByteMap.Entry light : lights.int2ByteEntrySet()) {
                into.mergeByte(light.getIntKey(), light.getByteValue(), (known, found) -> (byte) Math.max(known, found));
            }
        }

        // A neighbour neither the tile nor the cache holds was never generated, and the chunk's own judgement stands.
        private ChunkTop knownChunk(long key) {
            ChunkTop chunk = chunks.get(key);
            return chunk != null ? chunk : tops.getIfPresent(key);
        }

        private void addFacesAgainstNeighbours(TileVoxelsBuilder voxels, ChunkTop chunk, int chunkX, int chunkZ) {
            for (int side = ChunkBorders.NORTH; side <= ChunkBorders.EAST; side++) {
                int[] step = VisibleBlocks.SIDES[side];
                ChunkTop beside = knownChunk(keyOf(chunkX + step[0], chunkZ + step[2]));
                if (beside != null) {
                    int chunkMinX = chunkX << CHUNK_SHIFT;
                    int chunkMinZ = chunkZ << CHUNK_SHIFT;
                    chunk.visible().borders().facesAgainst(beside.visible().borders(), side,
                            (x, y, z, block, faceSide, light) -> voxels.addFace(chunkMinX + x, y, chunkMinZ + z, block, faceSide, light));
                }
            }
        }

        private ChunkTop chunkAt(int chunkX, int chunkZ) {
            long key = keyOf(chunkX, chunkZ);
            ChunkTop chunk = chunks.get(key);
            return chunk != null ? chunk : tops.get(key);
        }
    }

    /** The visible blocks of a square of the world, by their place in it; those outside the square are left out. */
    private static final class TileVoxelsBuilder {
        private static final int NOT_ADDED = -1;
        private final Long2IntOpenHashMap indexByPlace = new Long2IntOpenHashMap();
        private final int minX;
        private final int minZ;
        private final int size;
        private final ByteArrayList x = new ByteArrayList();
        private final ByteArrayList z = new ByteArrayList();
        private final ShortArrayList y = new ShortArrayList();
        private final List<String> blocks = new ArrayList<>();
        private final ByteArrayList faces = new ByteArrayList();
        private final ByteArrayList lights = new ByteArrayList();
        // Each block's face shades by side, SIDES of them a block, as a face shown later can come between.
        private final ShortArrayList shadesBySide = new ShortArrayList();
        private int shownFaces;

        TileVoxelsBuilder(int minX, int minZ, int size) {
            this.minX = minX;
            this.minZ = minZ;
            this.size = size;
        }

        void addVisible(VisibleBlocks visible, int chunkMinX, int chunkMinZ) {
            int shade = 0;
            for (int at = 0; at < visible.count(); at++) {
                int position = visible.positions()[at];
                int index = indexOf(chunkMinX + (position & CHUNK_MASK), position >> VisibleBlocks.POSITION_Y_SHIFT,
                        chunkMinZ + ((position >> CHUNK_SHIFT) & CHUNK_MASK), visible.blocks()[at], visible.lights()[at]);
                for (int side = 0; side < VisibleBlocks.SIDES.length; side++) {
                    if ((visible.faces()[at] & 1 << side) == 0) {
                        continue;
                    }
                    short faceShade = visible.shades()[shade++];
                    if (index != NOT_ADDED) {
                        show(index, side, faceShade);
                    }
                }
            }
        }

        /** Adds a block's face on a side at its place in the world, lit by {@code light} with no corner darkened. */
        void addFace(int worldX, int blockY, int worldZ, String block, int side, int light) {
            int at = indexOf(worldX, blockY, worldZ, block, (byte) 0);
            if (at != NOT_ADDED) {
                show(at, side, ChunkCells.plainShade(light));
            }
        }

        // The block's index, added at its place in the world unless already there; none outside the square.
        private int indexOf(int worldX, int blockY, int worldZ, String block, byte light) {
            int squareX = worldX - minX;
            int squareZ = worldZ - minZ;
            if (squareX < 0 || squareZ < 0 || squareX >= size || squareZ >= size) {
                return NOT_ADDED;
            }
            long place = ((long) blockY << Integer.SIZE) | ((long) squareZ << Short.SIZE) | squareX;
            int known = indexByPlace.getOrDefault(place, NOT_ADDED);
            if (known != NOT_ADDED) {
                return known;
            }
            int added = faces.size();
            indexByPlace.put(place, added);
            x.add((byte) squareX);
            z.add((byte) squareZ);
            y.add((short) blockY);
            blocks.add(block);
            faces.add((byte) 0);
            lights.add(light);
            shadesBySide.size(shadesBySide.size() + VisibleBlocks.SIDES.length);
            return added;
        }

        private void show(int at, int side, short shade) {
            byte shown = faces.getByte(at);
            if ((shown & 1 << side) == 0) {
                faces.set(at, (byte) (shown | 1 << side));
                shownFaces++;
            }
            shadesBySide.set(at * VisibleBlocks.SIDES.length + side, shade);
        }

        TileVoxels build() {
            short[] shades = new short[shownFaces];
            int shade = 0;
            for (int at = 0; at < faces.size(); at++) {
                for (int side = 0; side < VisibleBlocks.SIDES.length; side++) {
                    if ((faces.getByte(at) & 1 << side) != 0) {
                        shades[shade++] = shadesBySide.getShort(at * VisibleBlocks.SIDES.length + side);
                    }
                }
            }
            return new TileVoxels(x.toByteArray(), z.toByteArray(), y.toShortArray(), blocks.toArray(String[]::new), faces.toByteArray(),
                    lights.toByteArray(), shades);
        }
    }

    private static Long2ObjectMap<LongList> columnsByChunkOf(TileGrid grid) {
        Long2ObjectMap<LongList> columnsByChunk = new Long2ObjectOpenHashMap<>();
        for (int gridZ = 0; gridZ < grid.size(); gridZ++) {
            int worldZ = (int) Math.floor(grid.worldZ(gridZ));
            for (int gridX = 0; gridX < grid.size(); gridX++) {
                int worldX = (int) Math.floor(grid.worldX(gridX));
                long chunk = keyOf(worldX >> CHUNK_SHIFT, worldZ >> CHUNK_SHIFT);
                columnsByChunk.computeIfAbsent(chunk, ignored -> new LongArrayList()).add(keyOf(worldX, worldZ));
            }
        }
        return columnsByChunk;
    }

    private static void read(long key, ChunkTop chunk, boolean keepsChunk, int runLevel, LongList columns, Map<Long, ColumnSample> found,
                             Map<Long, ChunkTop> chunks) {
        readColumns(chunk, runLevel, columns, found);
        if (keepsChunk) {
            chunks.put(key, chunk);
        }
    }

    private ChunkTop topWithoutKeeping(long key) {
        ChunkTop known = tops.getIfPresent(key);
        if (known != null) {
            return known;
        }
        try {
            return generate(key);
        } catch (Exception failed) {
            throw new CompletionException(failed);
        }
    }

    private static void readColumns(ChunkTop chunk, int runLevel, LongList columns, Map<Long, ColumnSample> found) {
        for (long column : columns) {
            int worldX = (int) (column >> Integer.SIZE);
            int worldZ = (int) column;
            ColumnTop top = chunk.columns[(worldZ & CHUNK_MASK) * BLOCKS_ACROSS + (worldX & CHUNK_MASK)];
            AreaRuns runs = runLevel == 0 ? null : runsOf(chunk.runs[runLevel - 1], worldX & CHUNK_MASK, worldZ & CHUNK_MASK, runLevel);
            found.put(column, new ColumnSample(top, runs));
        }
    }

    private static AreaRuns runsOf(ColumnRuns runs, int x, int z, int level) {
        int areasAcross = BLOCKS_ACROSS >> level;
        int area = (z >> level) * areasAcross + (x >> level);
        int first = runs.firstRunOf(area);
        int last = first + runs.counts()[area];
        return new AreaRuns(Arrays.copyOfRange(runs.bottoms(), first, last), Arrays.copyOfRange(runs.tops(), first, last),
                Arrays.copyOfRange(runs.blocks(), first, last), Arrays.copyOfRange(runs.covers(), first, last),
                Arrays.copyOfRange(runs.coverShares(), first, last), Arrays.copyOfRange(runs.lights(), first, last),
                Arrays.copyOfRange(runs.occlusions(), first, last));
    }

    private static void awaitUnlessCancelled(Future<?> chunk, BooleanSupplier cancelled) {
        while (true) {
            BlockTiles.checkCancelled(cancelled);
            try {
                chunk.get(CANCEL_CHECK_MILLIS, TimeUnit.MILLISECONDS);
                return;
            } catch (TimeoutException stillGenerating) {
                // checked for cancelling again
            } catch (ExecutionException failed) {
                return;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Map tile render interrupted");
            }
        }
    }

    /**
     * One chunk to generate for a tile. The chunks of finer tiles go first, then those asked for first: a tile far out
     * spreads over thousands of chunks, and the ground near the camera, in finer tiles, is not kept waiting behind it.
     */
    private static final class ChunkTask extends FutureTask<Void> implements Comparable<ChunkTask> {
        private static final AtomicLong ASKED = new AtomicLong();
        private final double blocksPerColumn;
        private final long asked = ASKED.getAndIncrement();

        ChunkTask(Runnable generation, double blocksPerColumn) {
            super(generation, null);
            this.blocksPerColumn = blocksPerColumn;
        }

        @Override
        public int compareTo(ChunkTask other) {
            int byFineness = Double.compare(blocksPerColumn, other.blocksPerColumn);
            return byFineness != 0 ? byFineness : Long.compare(asked, other.asked);
        }
    }

    private static ThreadPoolExecutor idleEndingThreads() {
        ThreadPoolExecutor threads = new ThreadPoolExecutor(GENERATING_THREADS, GENERATING_THREADS, IDLE_THREAD_SECONDS, TimeUnit.SECONDS,
                new PriorityBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "Iris Studio Chunks");
                    thread.setDaemon(true);
                    return thread;
                });
        threads.allowCoreThreadTimeOut(true);
        return threads;
    }

    private ChunkTop generate(long key) throws Exception {
        return generate(key, Int2ByteMaps.EMPTY_MAP);
    }

    private ChunkTop generateUnchecked(long key, Int2ByteMap reachedBeside) {
        try {
            return generate(key, reachedBeside);
        } catch (Exception failed) {
            throw new CompletionException(failed);
        }
    }

    /** @param reachedBeside the cells along the chunk's sides the open air of the chunks beside it reaches, with its light */
    private ChunkTop generate(long key, Int2ByteMap reachedBeside) throws Exception {
        int chunkX = (int) (key >> Integer.SIZE);
        int chunkZ = (int) key;
        Hunk<NativeBlockState> blocks = generateBlocks(chunkX, chunkZ);
        IntBinaryOperator terrainY = terrainYOf(chunkX, chunkZ);
        int fluidHeight = engine.getDimension().getFluidHeight();
        ChunkCells cells = ChunkCells.of(blocks, terrainY, fluidHeight, this::seenByPlayers, reachedBeside);
        ColumnRuns[] runs = new ColumnRuns[ColumnRuns.MOST_LEVEL];
        for (int level = 1; level <= ColumnRuns.MOST_LEVEL; level++) {
            runs[level - 1] = ColumnRuns.of(blocks, level, terrainY, this::seenByPlayers, cells);
        }
        return new ChunkTop(topsOf(blocks, terrainY, this::seenByPlayers), VisibleBlocks.of(cells, reachedBeside), runs, reachedBeside);
    }

    // The chunk runs through the world's own stages into memory; nothing is placed in the world.
    private Hunk<NativeBlockState> generateBlocks(int chunkX, int chunkZ) throws Exception {
        int height = engine.getHeight();
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(BLOCKS_ACROSS, height, BLOCKS_ACROSS);
        Hunk<NativeBiome> biomes = Hunk.newArrayHunk(BLOCKS_ACROSS, height, BLOCKS_ACROSS);
        engine.generate(chunkX << CHUNK_SHIFT, chunkZ << CHUNK_SHIFT, blocks, biomes, false);
        return blocks;
    }

    // Each height read opens the world's generation history under a lock shared by every thread, and tracing the open
    // air asks for the same columns many times, so a chunk reads each of its columns once.
    private IntBinaryOperator terrainYOf(int chunkX, int chunkZ) {
        int[] known = new int[RINGED_ACROSS * RINGED_ACROSS];
        Arrays.fill(known, UNKNOWN_HEIGHT);
        return (x, z) -> {
            int worldX = (chunkX << CHUNK_SHIFT) + x;
            int worldZ = (chunkZ << CHUNK_SHIFT) + z;
            int ringedX = x + 1;
            int ringedZ = z + 1;
            if ((ringedX | ringedZ) < 0 || ringedX >= RINGED_ACROSS || ringedZ >= RINGED_ACROSS) {
                return engine.getHeight(worldX, worldZ, true);
            }
            int column = ringedZ * RINGED_ACROSS + ringedX;
            if (known[column] == UNKNOWN_HEIGHT) {
                known[column] = engine.getHeight(worldX, worldZ, true);
            }
            return known[column];
        };
    }

    // A plugin's block is written as a vanilla state in its place, which is what decides whether players walk through it.
    private NativeBlockState seenByPlayers(NativeBlockState block) {
        return seenByKey.computeIfAbsent(block.key(), key -> block.isCustom() ? block.placementBaseState() : block);
    }

    private static long keyOf(int chunkX, int chunkZ) {
        return ((long) chunkX << Integer.SIZE) | (chunkZ & 0xFFFFFFFFL);
    }

    /**
     * @param runs          the chunk's runs of solid blocks in areas 2, 4, 8 and 16 blocks across, for coarser tiles
     * @param reachedBeside the cells along its sides found reached through the chunks beside it, which it was traced from,
     *                      with the light there
     */
    private record ChunkTop(ColumnTop[] columns, VisibleBlocks visible, ColumnRuns[] runs, Int2ByteMap reachedBeside) {
        int bytes() {
            int raisedBlocks = 0;
            for (ColumnTop column : columns) {
                raisedBlocks += column.raised().count();
            }
            int runs = 0;
            for (ColumnRuns level : this.runs) {
                runs += level.tops().length;
            }
            return CHUNK_TOP_BYTES + raisedBlocks * RAISED_BLOCK_BYTES + visible.count() * VISIBLE_BLOCK_BYTES + runs * RUN_BYTES
                    + visible.shades().length * Short.BYTES + visible.borders().bytes() + reachedBeside.size() * (Integer.BYTES + Byte.BYTES);
        }
    }

    /**
     * The top of each column of a chunk's blocks, row by row from the north west.
     *
     * @param terrainY      the height of the terrain's top block in each column, by its x and z in the chunk, which
     *                      the blocks above stand on
     * @param seenByPlayers the state players see in place of a block, which decides whether it is solid; the block
     *                      itself for all but a plugin's
     */
    static ColumnTop[] topsOf(Hunk<NativeBlockState> blocks, IntBinaryOperator terrainY, UnaryOperator<NativeBlockState> seenByPlayers) {
        ColumnTop[] columns = new ColumnTop[BLOCKS_ACROSS * BLOCKS_ACROSS];
        for (int z = 0; z < BLOCKS_ACROSS; z++) {
            for (int x = 0; x < BLOCKS_ACROSS; x++) {
                columns[z * BLOCKS_ACROSS + x] = topOf(blocks, x, z, terrainY.applyAsInt(x, z), seenByPlayers);
            }
        }
        return columns;
    }

    // The ground is the highest solid block at or under the terrain's top, so a cave open to the sky lowers it. Solid
    // blocks above it, such as a tree, are raised; what stands on the ground without being solid, such as grass or a
    // layer of snow, is its cover. A column with nothing solid under its raised blocks takes the highest as its ground.
    private static ColumnTop topOf(Hunk<NativeBlockState> blocks, int x, int z, int terrainY, UnaryOperator<NativeBlockState> seenByPlayers) {
        RaisedBlocks raised = new RaisedBlocks();
        for (int y = blocks.getHeight() - 1; y >= 0; y--) {
            NativeBlockState block = blocks.get(x, y, z);
            if (block == null || !isSolid(seenByPlayers.apply(block))) {
                continue;
            }
            if (y > terrainY) {
                raised.add(y, block.key());
                continue;
            }
            return new ColumnTop(y, block.key(), coverOn(blocks, x, y, z, seenByPlayers), raised.toRaised());
        }
        return raised.isEmpty() ? ColumnTop.NOTHING : topOf(blocks, x, z, blocks.getHeight(), seenByPlayers);
    }

    private static String coverOn(Hunk<NativeBlockState> blocks, int x, int groundY, int z, UnaryOperator<NativeBlockState> seenByPlayers) {
        NativeBlockState above = groundY + 1 < blocks.getHeight() ? blocks.get(x, groundY + 1, z) : null;
        boolean isCover = above != null && !above.isAir() && !above.isFluid() && !isSolid(seenByPlayers.apply(above));
        return isCover ? above.key() : null;
    }

    private static boolean isSolid(NativeBlockState block) {
        return !block.isAir() && !block.isFluid() && block.isSolid();
    }

    private static final class RaisedBlocks {
        private final ShortArrayList ys = new ShortArrayList();
        private final List<String> blocks = new ArrayList<>();

        void add(int y, String block) {
            ys.add((short) y);
            blocks.add(block);
        }

        boolean isEmpty() {
            return blocks.isEmpty();
        }

        Raised toRaised() {
            return isEmpty() ? Raised.NONE : new Raised(ys.toShortArray(), blocks.toArray(String[]::new));
        }
    }
}
