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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.FluidSeams;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.transition.BoundaryColumnGeometry;
import art.arcane.iris.generation.transition.BoundaryGeometryInfluence;
import art.arcane.iris.generation.transition.GenerationBlend;
import art.arcane.iris.generation.transition.TransitionGeometryBlender;
import art.arcane.iris.generation.transition.EpochTransition;
import art.arcane.iris.generation.transition.TransitionDisplacement;

/**
 * The water and ground hydrology leaves in each column once its rasters are settled against their neighbours and
 * blended across transition seams. Settled chunks are kept per thread.
 */
final class EffectiveWaterField {
    private static final double SEAM_DAM_REACH = GenerationBlend.newEpochWeight(1D, TransitionDisplacement.SEAM_BLEND_WIDTH);
    private static final int CONTAINMENT_DISTANCE = 2;
    private static final int CHUNK_COLUMNS = 256;
    private static final int AROUND_CHUNKS = 9;
    private static final int OWN_CHUNK_SLOT = 4;
    private static final int HEAD_WINDOW_SIZE = 18;

    /** The natural terrain the water settles on, read lazily so later changes to the natural streams are seen. */
    interface NaturalGround {
        int trueHeight(int x, int z);

        Terrain3DColumn column(int x, int z);

        double seaLevel(int x, int z);
    }

    private final ThreadSlots<EffectiveWater.Chunks> effectiveChunks = new ThreadSlots<>(EffectiveWater.Chunks::new);
    private final HydrologyRuntime hydrology;
    private final EpochTransition transitionPlan;
    private final TransitionDisplacement displacement;
    private final NaturalGround natural;

    EffectiveWaterField(HydrologyRuntime hydrology, EpochTransition transitionPlan, TransitionDisplacement displacement,
                        NaturalGround natural) {
        this.hydrology = hydrology;
        this.transitionPlan = transitionPlan;
        this.displacement = displacement;
        this.natural = natural;
    }

    boolean ownsTerrain(int x, int z) {
        EffectiveWater.Chunk chunk = effectiveChunk(x >> 4, z >> 4);
        if (chunk != null) {
            return chunk.owned(x & 15, z & 15);
        }
        ChunkWaterRaster raster = rasterAt(x, z);
        if (raster.empty()) {
            return false;
        }
        double weight = seamWeight(x, z);
        if (weight == 0D) {
            return false;
        }
        return raster.shoreDistance(x & 15, z & 15) <= CONTAINMENT_DISTANCE || owns(raster, x, z, effectiveColumn(raster, x, z, weight));
    }

    void prepare(int chunkX, int chunkZ) {
        if (!hydrology.enabled()) {
            return;
        }
        ChunkWaterRaster[] around = new ChunkWaterRaster[AROUND_CHUNKS];
        for (int slot = 0; slot < around.length; slot++) {
            int rasterX = chunkX + slot % 3 - 1;
            int rasterZ = chunkZ + slot / 3 - 1;
            around[slot] = hydrology.raster(rasterX, rasterZ);
            if (around[slot].provisional()) {
                throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ + " cannot be generated: the water raster of chunk "
                        + rasterX + "," + rasterZ + " is not planned on this thread. Hydrology generates only off the server thread.");
            }
        }
        effectiveChunks.get().put(chunkX, chunkZ, buildEffectiveChunk(chunkX, chunkZ, around));
    }

    /** The settled column at a block, or {@link EffectiveWater#NATURAL} where hydrology leaves the natural terrain alone. */
    long column(int blockX, int blockZ) {
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        if (chunk != null) {
            return chunk.column(blockX & 15, blockZ & 15);
        }
        ChunkWaterRaster raster = rasterAt(blockX, blockZ);
        if (raster.empty()) {
            return EffectiveWater.NATURAL;
        }
        double weight = seamWeight(blockX, blockZ);
        return weight == 0D ? EffectiveWater.NATURAL : effectiveColumn(raster, blockX, blockZ, weight);
    }

    WaterRole role(int blockX, int blockZ) {
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        if (chunk != null) {
            return chunk.role(blockX & 15, blockZ & 15);
        }
        ChunkWaterRaster raster = rasterAt(blockX, blockZ);
        if (raster.empty() || seamWeight(blockX, blockZ) == 0D) {
            return WaterRole.NONE;
        }
        if (raster.waterHead(blockX & 15, blockZ & 15) == EffectiveWater.DRY) {
            return raster.role(blockX & 15, blockZ & 15);
        }
        return effectiveRole(raster, blockX, blockZ, effectiveColumn(raster, blockX, blockZ, seamWeight(blockX, blockZ)));
    }

    String fluidProfile(int x, int z) {
        EffectiveWater.Chunk chunk = effectiveChunk(x >> 4, z >> 4);
        return chunk != null && chunk.raster() != null ? chunk.fluid(x & 15, z & 15) : rasterAt(x, z).fluid(x & 15, z & 15);
    }

    /** The raster of the settled chunk holding a block, falling back to the planned raster when the chunk is not settled. */
    ChunkWaterRaster settledRasterAt(int blockX, int blockZ) {
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        return chunk != null && chunk.raster() != null ? chunk.raster() : rasterAt(blockX, blockZ);
    }

    ChunkWaterRaster rasterAt(int blockX, int blockZ) {
        ChunkWaterRaster raster = hydrology.rasterAt(blockX, blockZ);
        if (raster.provisional()) {
            ProvisionalSampling.mark();
        }
        return raster;
    }

    boolean planned(int x, int z) {
        return !rasterAt(x, z).provisional();
    }

    double seamWeight(int blockX, int blockZ) {
        return displacement == null ? 1D : displacement.seamWeight(blockX, blockZ);
    }

    void heads(int chunkX, int chunkZ, ChunkWaterRaster[] around, int[] heads) {
        long[] settled = new long[HEAD_WINDOW_SIZE * HEAD_WINDOW_SIZE];
        EffectiveWater.settleGrid((chunkX << 4) - 1, (chunkZ << 4) - 1, HEAD_WINDOW_SIZE, HEAD_WINDOW_SIZE,
                rasterColumns(chunkX, chunkZ, around), settled);
        for (int index = 0; index < settled.length; index++) {
            heads[index] = EffectiveWater.head(settled[index]);
        }
    }

    private boolean owns(ChunkWaterRaster raster, int x, int z, long column) {
        return raster.shoreDistance(x & 15, z & 15) <= CONTAINMENT_DISTANCE || EffectiveWater.head(column) != EffectiveWater.DRY
                || EffectiveWater.ground(column) != natural.trueHeight(x, z);
    }

    private static WaterRole effectiveRole(ChunkWaterRaster raster, int x, int z, long column) {
        boolean rasterWet = raster.waterHead(x & 15, z & 15) != EffectiveWater.DRY;
        return rasterWet && EffectiveWater.head(column) == EffectiveWater.DRY ? WaterRole.NONE : raster.role(x & 15, z & 15);
    }

    private EffectiveWater.Chunk effectiveChunk(int chunkX, int chunkZ) {
        if (!hydrology.enabled()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        EffectiveWater.Chunks known = effectiveChunks.get();
        EffectiveWater.Chunk chunk = known.get(chunkX, chunkZ);
        if (chunk != null) {
            return chunk;
        }
        ChunkWaterRaster[] around = new ChunkWaterRaster[AROUND_CHUNKS];
        around[OWN_CHUNK_SLOT] = hydrology.raster(chunkX, chunkZ);
        if (around[OWN_CHUNK_SLOT].provisional()) {
            ProvisionalSampling.mark();
            return EffectiveWater.Chunk.EMPTY;
        }
        if (!around[OWN_CHUNK_SLOT].empty() && !fillNeighbourRasters(chunkX, chunkZ, around)) {
            ProvisionalSampling.mark();
            return null;
        }
        chunk = buildEffectiveChunk(chunkX, chunkZ, around);
        known.put(chunkX, chunkZ, chunk);
        return chunk;
    }

    /** Reads the eight rasters around a chunk in slot order, stopping at the first one not planned yet. */
    private boolean fillNeighbourRasters(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        for (int slot = 0; slot < around.length; slot++) {
            if (slot == OWN_CHUNK_SLOT) {
                continue;
            }
            around[slot] = hydrology.raster(chunkX + slot % 3 - 1, chunkZ + slot / 3 - 1);
            if (around[slot].provisional()) {
                return false;
            }
        }
        return true;
    }

    private EffectiveWater.Chunk buildEffectiveChunk(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        ChunkWaterRaster own = around[OWN_CHUNK_SLOT];
        if (own.empty()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        long[] columns = new long[CHUNK_COLUMNS];
        EffectiveWater.settleGrid(chunkX << 4, chunkZ << 4, 16, 16, rasterColumns(chunkX, chunkZ, around), columns);
        WaterRole[] roles = new WaterRole[CHUNK_COLUMNS];
        boolean[] owned = new boolean[CHUNK_COLUMNS];
        for (int index = 0; index < columns.length; index++) {
            int x = (chunkX << 4) + (index & 15);
            int z = (chunkZ << 4) + (index >> 4);
            if (seamWeight(x, z) == 0D) {
                columns[index] = EffectiveWater.NATURAL;
                roles[index] = WaterRole.NONE;
                continue;
            }
            roles[index] = effectiveRole(own, x, z, columns[index]);
            owned[index] = owns(own, x, z, columns[index]);
        }
        return new EffectiveWater.Chunk(columns, roles, owned, own, sealedFluids(chunkX, chunkZ, around));
    }

    private String[] sealedFluids(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        HydrologySettings settings = hydrology.settings();
        if (settings.seams().isEmpty()) {
            return null;
        }
        return FluidSeams.seal(settings.seams(), settings.seed(), chunkX, chunkZ, new FluidSeams.Columns() {
            @Override
            public String fluid(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                if (raster.empty() || seamWeight(x, z) == 0D || !raster.role(x & 15, z & 15).wet()) {
                    return null;
                }
                return raster.fluid(x & 15, z & 15);
            }

            @Override
            public boolean sea(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                int ground = raster.empty() || seamWeight(x, z) == 0D ? natural.trueHeight(x, z) : raster.terrainHeight(x & 15, z & 15);
                return ground < natural.seaLevel(x, z);
            }
        });
    }

    private EffectiveWater.Columns rasterColumns(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        return new EffectiveWater.Columns() {
            @Override
            public long pre(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                if (raster == null || raster.empty()) {
                    return EffectiveWater.column(0, EffectiveWater.DRY);
                }
                double weight = seamWeight(x, z);
                return weight == 0D ? EffectiveWater.column(0, EffectiveWater.DRY) : preColumn(raster, x, z, weight);
            }

            @Override
            public boolean rasterWet(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                return raster != null && raster.waterHead(x & 15, z & 15) != EffectiveWater.DRY && seamWeight(x, z) != 0D;
            }
        };
    }

    private static int aroundSlot(int chunkX, int chunkZ, int x, int z) {
        return ((z >> 4) - chunkZ + 1) * 3 + (x >> 4) - chunkX + 1;
    }

    private int seamGround(ChunkWaterRaster raster, int blockX, int blockZ, double weight) {
        int terrain = raster.terrainHeight(blockX & 15, blockZ & 15);
        if (weight == 1D) {
            return terrain;
        }
        int naturalHeight = natural.trueHeight(blockX, blockZ);
        return terrain >= naturalHeight ? terrain : GenerationBlend.interpolateHeight(naturalHeight, terrain, weight);
    }

    private long effectiveColumn(ChunkWaterRaster raster, int blockX, int blockZ, double weight) {
        long column = preColumn(raster, blockX, blockZ, weight);
        if (raster.waterHead(blockX & 15, blockZ & 15) == EffectiveWater.DRY) {
            return column;
        }
        return EffectiveWater.settle(column, neighbourColumn(blockX + 1, blockZ), neighbourColumn(blockX - 1, blockZ),
                neighbourColumn(blockX, blockZ + 1), neighbourColumn(blockX, blockZ - 1));
    }

    private long neighbourColumn(int blockX, int blockZ) {
        ChunkWaterRaster raster = rasterAt(blockX, blockZ);
        if (raster.empty() || raster.waterHead(blockX & 15, blockZ & 15) == EffectiveWater.DRY) {
            return EffectiveWater.column(0, EffectiveWater.DRY);
        }
        double weight = seamWeight(blockX, blockZ);
        return weight == 0D ? EffectiveWater.column(0, EffectiveWater.DRY) : preColumn(raster, blockX, blockZ, weight);
    }

    private long preColumn(ChunkWaterRaster raster, int blockX, int blockZ, double weight) {
        int ground = seamGround(raster, blockX, blockZ, weight);
        int head = raster.waterHead(blockX & 15, blockZ & 15);
        if (head == EffectiveWater.DRY || ground >= head) {
            return EffectiveWater.column(ground, EffectiveWater.DRY);
        }
        return weight <= SEAM_DAM_REACH && seamDammed(blockX, blockZ, ground, head) ? EffectiveWater.column(head + 1, EffectiveWater.DRY)
                : EffectiveWater.column(ground, head);
    }

    private boolean seamDammed(int blockX, int blockZ, int ground, int head) {
        return damNeighbour(blockX + 1, blockZ, ground, head) || damNeighbour(blockX - 1, blockZ, ground, head)
                || damNeighbour(blockX, blockZ + 1, ground, head) || damNeighbour(blockX, blockZ - 1, ground, head);
    }

    private boolean damNeighbour(int blockX, int blockZ, int ground, int head) {
        if (seamWeight(blockX, blockZ) != 0D) {
            return false;
        }
        BoundaryGeometryInfluence influence = transitionPlan == null
                ? BoundaryGeometryInfluence.none() : transitionPlan.geometryAt(blockX, blockZ);
        if (influence.newTerrainWeight() == 1D || influence.contributions().isEmpty()) {
            return natural.trueHeight(blockX, blockZ) < head;
        }
        BoundaryColumnGeometry layout = influence.contributions().get(0).geometry();
        return TransitionGeometryBlender.anyBlendedVoxel(influence, paintedNaturalColumn(blockX, blockZ, layout.minimumY(), layout.height()),
                ground + 1, head, (y, voxel) -> voxel.phase() != BoundaryColumnGeometry.Phase.SOLID || savedProtected(influence, y));
    }

    private static boolean savedProtected(BoundaryGeometryInfluence influence, int y) {
        for (BoundaryGeometryInfluence.Contribution contribution : influence.contributions()) {
            BoundaryColumnGeometry saved = contribution.geometry();
            if (saved.voxelAt(saved.minimumY() + y).protectedContent()) {
                return true;
            }
        }
        return false;
    }

    private BoundaryColumnGeometry paintedNaturalColumn(int blockX, int blockZ, int minimumY, int height) {
        int ground = natural.trueHeight(blockX, blockZ);
        int fluid = Math.max(ground, (int) Math.round(natural.seaLevel(blockX, blockZ)));
        Terrain3DColumn column = natural.column(blockX, blockZ);
        PaintedColumnRuns runs = PaintedColumnRuns.start(height);
        for (int y = 0; y < height; y++) {
            runs.add(y > ground ? y <= fluid ? PaintedColumnRuns.FLUID : PaintedColumnRuns.AIR
                    : column == null || column.isSolid(y) ? PaintedColumnRuns.GROUND : PaintedColumnRuns.AIR);
        }
        return runs.build(minimumY);
    }
}
