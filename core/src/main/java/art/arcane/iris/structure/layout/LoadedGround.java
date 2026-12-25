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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.mantle.CaveForecast;
import art.arcane.iris.generation.mantle.LooseWood;
import art.arcane.iris.generation.mantle.ObjectTerrainSampler;
import art.arcane.iris.generation.mantle.RecordedCells;
import art.arcane.iris.generation.mantle.RecordedMantles;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongCollection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The ground of loaded chunks, read under their trees and plants, and over the caves that come out in it. Each chunk is
 * read on the thread that owns it; after that a layout can be planned on any thread.
 */
public final class LoadedGround implements LayoutTerrain {
    /** What else lies on the ground or hangs in a tree. */
    private static final Set<String> ON_THE_GROUND = Set.of("minecraft:snow", "minecraft:pumpkin", "minecraft:melon", "minecraft:bee_nest",
            "minecraft:creaking_heart");
    /** Only generation leaves it; what somebody digs is plain air. */
    private static final String CAVE_AIR = "minecraft:cave_air";
    private static final int UNKNOWN = Integer.MIN_VALUE;

    private final int minX;
    private final int minZ;
    private final int size;
    private final int minY;
    private final int maxY;
    private final int[] ground;
    private final int[] water;
    /** How high the object that stands in the ground reaches in one piece; the ground itself where none does. */
    private final int[] rooted;
    /** How high the air of a cave stands on dry ground, with or without lava under it; the ground itself where none does. */
    private final int[] opened;
    /** The land the engine makes; {@link #UNKNOWN} in a chunk of an older version of the pack. */
    private final int[] land;
    /** What a cave took at a mouth, from the land down; null in every other column. */
    private final NativeBlockState[][] carved;
    private final @Nullable CaveForecast caves;
    private final LooseWood looseWood = new LooseWood();

    private LoadedGround(@Nullable CaveForecast caves, int minX, int minZ, int size, int minY, int maxY) {
        this.caves = caves;
        this.minX = minX;
        this.minZ = minZ;
        this.size = size;
        this.minY = minY;
        this.maxY = maxY;
        this.ground = new int[size * size];
        this.water = new int[size * size];
        this.rooted = new int[size * size];
        this.opened = new int[size * size];
        this.land = new int[size * size];
        Arrays.fill(land, UNKNOWN);
        this.carved = new NativeBlockState[size * size][];
    }

    /**
     * Done once every chunk up to {@code radius} chunks away is read. Columns farther out count as the nearest one that was read.
     *
     * @param engine knows the land it generated here with its caves, trees and objects, whatever they are made of; null in a world without one
     */
    public static CompletableFuture<LoadedGround> read(IObjectPlacer placer, @Nullable Engine engine, IrisData data, int chunkX, int chunkZ,
                                                       int radius, int minY, int maxY, ChunkThreads threads) {
        LoadedGround ground = new LoadedGround(engine == null ? null : new CaveForecast(engine), chunkX - radius << 4, chunkZ - radius << 4, 2 * radius + 1 << 4, minY, maxY);
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = chunkX - radius; x <= chunkX + radius; x++) {
            for (int z = chunkZ - radius; z <= chunkZ + radius; z++) {
                chunks.add(new ChunkPos(x, z));
            }
        }
        return readObjects(engine, chunks).thenCompose(objects -> {
            List<CompletableFuture<?>> reading = new ArrayList<>();
            for (int turn = 0; turn < chunks.size(); turn++) {
                ChunkPos chunk = chunks.get(turn);
                CompletableFuture<?> read = ground.readChunk(placer, data, chunk, objects.get(turn), turn, threads);
                reading.add(objects.get(turn).isOlder() ? read : read.thenRunAsync(() -> ground.restoreLand(engine, chunk), MultiBurst.burst));
            }
            return all(reading);
        }).thenApply(ignored -> ground);
    }

    private static CompletableFuture<List<RecordedCells>> readObjects(@Nullable Engine engine, List<ChunkPos> chunks) {
        if (engine == null) {
            return CompletableFuture.completedFuture(Collections.nCopies(chunks.size(), RecordedCells.NONE));
        }
        return CompletableFuture.supplyAsync(() -> new RecordedMantles(engine), MultiBurst.burst).thenCompose(mantles -> {
            List<CompletableFuture<RecordedCells>> objects = new ArrayList<>();
            try {
                for (ChunkPos chunk : chunks) {
                    objects.add(CompletableFuture.supplyAsync(() -> RecordedCells.of(mantles, engine.getMinHeight(), chunk.x(), chunk.z()), MultiBurst.burst));
                }
            } catch (RuntimeException rejected) {
                objects.add(CompletableFuture.failedFuture(rejected));
            }
            return all(objects).whenComplete((ignored, failure) -> mantles.close())
                    .thenApply(ignored -> objects.stream().map(CompletableFuture::join).toList());
        });
    }

    private static CompletableFuture<Void> all(List<? extends CompletableFuture<?>> futures) {
        return CompletableFuture.allOf(futures.toArray(CompletableFuture<?>[]::new));
    }

    /** The land closes where an object that stands in it is taken out, and over a cave that comes out in it. */
    private void restoreLand(Engine engine, ChunkPos chunk) {
        ObjectTerrainSampler terrain = new ObjectTerrainSampler(engine);
        for (int x = chunk.x() << 4; x < chunk.x() + 1 << 4; x++) {
            for (int z = chunk.z() << 4; z < chunk.z() + 1 << 4; z++) {
                int column = column(x, z);
                int natural = engine.getMinHeight() + Engine.hostHeight(engine, x, z, true);
                land[column] = natural;
                if (natural <= ground[column]) {
                    continue;
                }
                ground[column] = Math.min(natural, rooted[column]);
                if (ground[column] < natural && (opened[column] >= natural || caves.isMouth(x, z))) {
                    carved[column] = blocks(terrain, x, z, ground[column] + 1 - engine.getMinHeight(), natural - engine.getMinHeight());
                    ground[column] = natural;
                    water[column] = water[column] > natural ? water[column] : DRY;
                }
            }
        }
    }

    /** From the higher one down, both heights counted from the bottom of the world and included. */
    private static NativeBlockState[] blocks(ObjectTerrainSampler terrain, int x, int z, int from, int to) {
        NativeBlockState[] blocks = new NativeBlockState[to - from + 1];
        for (int y = from; y <= to; y++) {
            blocks[to - y] = terrain.block(x, y, z, false, false);
        }
        return blocks;
    }

    private CompletableFuture<?> readChunk(IObjectPlacer placer, IrisData data, ChunkPos chunk, RecordedCells objects, int turn, ChunkThreads threads) {
        CompletableFuture<Void> read = new CompletableFuture<>();
        boolean accepted = threads.run(chunk.x(), chunk.z(), turn, () -> {
            try {
                for (int x = chunk.x() << 4; x < chunk.x() + 1 << 4; x++) {
                    for (int z = chunk.z() << 4; z < chunk.z() + 1 << 4; z++) {
                        readColumn(placer, data, x, z, objects);
                    }
                }
                read.complete(null);
            } catch (Throwable e) {
                read.completeExceptionally(e);
            }
        });
        if (!accepted) {
            read.completeExceptionally(new IllegalStateException("Could not read the ground of chunk " + chunk.x() + ", " + chunk.z()));
        }
        return read;
    }

    private void readColumn(IObjectPlacer placer, IrisData data, int x, int z, RecordedCells objects) {
        int y = Math.min(maxY, placer.getHighest(x, z, data, false));
        int surface = DRY;
        int ice = DRY;
        int object = Integer.MIN_VALUE;
        while (y > minY) {
            NativeBlockState state = placer.get(x, y, z);
            if (state != null && state.isFluid() && surface == DRY) {
                surface = Math.max(y, ice);
            }
            boolean solid = state != null && state.isSolid() && !B.isAirOrFluid(state);
            boolean recorded = solid && objects.has(x, y, z);
            if (solid && !recorded && isAboveGround(state)) {
                looseWood.add(x, y, z, state);
            } else if (solid && !recorded) {
                if (surface != DRY || !isFrozen(state)) {
                    break;
                }
                ice = Math.max(ice, y);
            }
            object = recorded ? Math.max(object, y) : Integer.MIN_VALUE;
            y--;
        }
        int column = column(x, z);
        ground[column] = surface == DRY && ice != DRY ? ice : y;
        water[column] = surface;
        rooted[column] = Math.max(object, y);
        opened[column] = y;
        for (int above = y + 1; surface == DRY && above <= maxY; above++) {
            NativeBlockState state = placer.get(x, above, z);
            if (state != null && CAVE_AIR.equals(state.key())) {
                opened[column] = above;
            } else if (!B.isFluid(state)) {
                break;
            }
        }
    }

    private static boolean isAboveGround(NativeBlockState state) {
        return B.isSolidPlant(state) || ON_THE_GROUND.contains(TreeBlockMaterial.of(state).materialKey());
    }

    /** Whether water may lie under the block. A frozen lake is no ground to build on. */
    private static boolean isFrozen(NativeBlockState state) {
        String key = state.key();
        return key != null && (key.endsWith("ice") || key.equals("minecraft:snow_block"));
    }

    private int column(int x, int z) {
        return (nearest(x, minX) - minX) * size + nearest(z, minZ) - minZ;
    }

    private int nearest(int block, int min) {
        return Math.clamp(block, min, min + size - 1);
    }

    /** What stands on the ground or hangs over it and belongs to no recorded object. */
    public LooseWood looseWood() {
        return looseWood;
    }

    @Override
    public int ground(int x, int z) {
        return ground[column(x, z)];
    }

    @Override
    public int waterSurface(int x, int z) {
        return water[column(x, z)];
    }

    @Override
    public boolean isMouth(int x, int z) {
        return carved[column(x, z)] != null;
    }

    @Override
    public @Nullable NativeBlockState carved(int x, int y, int z) {
        int column = column(x, z);
        int depth = ground[column] - y;
        return carved[column] == null || depth < 0 || depth >= carved[column].length ? null : carved[column][depth];
    }

    @Override
    public int hole(int x, int y, int z) {
        int column = column(x, z);
        return caves == null || ground[column] != land[column] ? 0
                : caves.hole(nearest(x, minX), nearest(z, minZ), ground[column] - Math.min(y, ground[column]), ROOF);
    }

    @Override
    public boolean showsCaves() {
        return caves != null;
    }

    @Override
    public boolean isCave(int x, int y, int z) {
        int under = land[column(x, z)] - y;
        return under < 0 || caves != null && caves.isOpen(nearest(x, minX), nearest(z, minZ), under);
    }

    @Override
    public void expectCaves(LongCollection columns) {
        if (caves != null) {
            caves.prepare(columns);
        }
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int maxY() {
        return maxY;
    }

    /** Runs work on the thread that owns a chunk. */
    public interface ChunkThreads {
        /**
         * @param turn counts the chunks up from 0, for spreading them over several ticks
         * @return whether the task will run
         */
        boolean run(int chunkX, int chunkZ, int turn, Runnable task);
    }

    private record ChunkPos(int x, int z) {
    }
}
