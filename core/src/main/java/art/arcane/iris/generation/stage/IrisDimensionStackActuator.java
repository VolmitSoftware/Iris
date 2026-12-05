/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.DimensionTerrainContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineAssignedActuator;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.matter.MatterStructurePOI;
import art.arcane.volmlib.util.matter.MatterUpdate;

import java.util.ArrayList;
import java.util.List;

public final class IrisDimensionStackActuator extends EngineAssignedActuator<NativeBlockState> {
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");
    private static final BoundBlockState BEDROCK = BoundBlockState.of("BEDROCK");
    private static final List<Class<?>> REPLACED_METADATA = List.of(
            TileWrapper.class,
            Identifier.class,
            String.class,
            TreeBlockMaterial.class,
            MatterCavern.class,
            HydrologyCaveCell.class,
            MatterMarker.class,
            MatterStructurePOI.class,
            MatterUpdate.class
    );

    private final RNG rng;

    public IrisDimensionStackActuator(Engine engine) {
        super(engine, "Dimension Stack");
        rng = new RNG(engine.getSeedManager().getTerrain());
    }

    @BlockCoordinates
    @Override
    public void onActuate(
            int x,
            int z,
            Hunk<NativeBlockState> blocks,
            boolean multicore,
            ChunkContext context
    ) {
        if (getEngine().getDimensionStackContext() == null) {
            return;
        }
        MantleChunk<Matter> mantleChunk = getEngine().getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            MetadataCleaner metadata = new MetadataCleaner(mantleChunk, blocks.getHeight());
            for (int localX = 0; localX < blocks.getWidth(); localX++) {
                int worldX = x + localX;
                for (int localZ = 0; localZ < blocks.getDepth(); localZ++) {
                    renderLayers(
                            localX,
                            localZ,
                            worldX,
                            z + localZ,
                            blocks,
                            context.getDimensionStackLayout(localX, localZ),
                            metadata
                    );
                }
            }
        } finally {
            if (mantleChunk != null) {
                mantleChunk.release();
            }
        }
    }

    public static void clearHostNaturalMetadata(Engine engine, int x, int z, int height, ChunkContext context) {
        if (!context.hasDimensionStack() || !context.getComplex().allowsMantleChunkWrite(x >> 4, z >> 4)) {
            return;
        }
        context.setCaveTerrain(null);
        MantleChunk<Matter> chunk = engine.getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            synchronized (chunk) {
                clearNaturalMetadata(chunk, context, height);
            }
        } finally {
            chunk.release();
        }
    }

    static void clearNaturalMetadata(MantleChunk<Matter> chunk, ChunkContext context, int height) {
        MetadataCleaner metadata = new MetadataCleaner(chunk, height);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                DimensionStackLayout layout = context.getDimensionStackLayout(x, z);
                if (layout == null) {
                    continue;
                }
                for (int y = 0; y < height; y++) {
                    if (layout.isHostFeatureProtectedY(y)) {
                        metadata.clear(x, y, z);
                    }
                }
            }
        }
    }

    private void renderLayers(
            int localX,
            int localZ,
            int worldX,
            int worldZ,
            Hunk<NativeBlockState> blocks,
            DimensionStackLayout layout,
            MetadataCleaner metadata
    ) {
        if (layout == null) {
            return;
        }
        List<DimensionStackLayout.Layer> layers = layout.layersBottomToTop();
        for (int layerIndex = 1; layerIndex < layers.size(); layerIndex++) {
            DimensionStackLayout.Layer layer = layers.get(layerIndex);
            clearGap(localX, localZ, blocks, layers.get(layerIndex - 1), layer, metadata);
            if (layer.visible()) {
                renderLayer(localX, localZ, worldX, worldZ, blocks, layer, metadata);
            }
        }
    }

    private void clearGap(
            int localX,
            int localZ,
            Hunk<NativeBlockState> output,
            DimensionStackLayout.Layer lower,
            DimensionStackLayout.Layer upper,
            MetadataCleaner metadata
    ) {
        int minimumY = (int) Math.max(0L, (long) lower.contentTopY() + 1L);
        int maximumY = (int) Math.min(
                (long) output.getHeight() - 1L,
                (long) upper.localBaseY() - 1L
        );
        for (int y = minimumY; y <= maximumY; y++) {
            metadata.clear(localX, y, localZ);
            output.setRaw(localX, y, localZ, AIR.get());
        }
    }

    private void renderLayer(
            int localX,
            int localZ,
            int worldX,
            int worldZ,
            Hunk<NativeBlockState> output,
            DimensionStackLayout.Layer layer,
            MetadataCleaner metadata
    ) {
        new LayerColumn(localX, localZ, worldX, worldZ, output, layer, metadata).render();
    }

    /**
     * Paints one stacked layer into one column from its top down. The surface and ceiling palettes are generated
     * lazily and regenerated whenever the column reaches a new surface, so the random draws follow the painted spans.
     */
    private final class LayerColumn {
        private final int localX;
        private final int localZ;
        private final int worldX;
        private final int worldZ;
        private final Hunk<NativeBlockState> output;
        private final DimensionStackLayout.Layer layer;
        private final MetadataCleaner metadata;
        private final DimensionTerrainContext terrainContext;
        private final IrisDimension dimension;
        private final PackRuntime runtime;
        private final IrisBiome biome;
        private final int bedrockDepth;
        private final KList<NativeBlockState> seaBlocks;
        private KList<NativeBlockState> surfaceBlocks;
        private KList<NativeBlockState> ceilingBlocks;
        private int paletteSurfaceY;
        private int terrainSpan;
        private int spanCeilingY;

        private LayerColumn(
                int localX,
                int localZ,
                int worldX,
                int worldZ,
                Hunk<NativeBlockState> output,
                DimensionStackLayout.Layer layer,
                MetadataCleaner metadata
        ) {
            this.localX = localX;
            this.localZ = localZ;
            this.worldX = worldX;
            this.worldZ = worldZ;
            this.output = output;
            this.layer = layer;
            this.metadata = metadata;
            this.terrainContext = layer.terrainContext();
            this.dimension = terrainContext.getDimension();
            this.runtime = PackRuntime.of(getEngine(), terrainContext.getData());
            this.biome = layer.biome();
            this.bedrockDepth = dimension.isBedrock() ? 1 : 0;
            int surfaceDepth = Math.max(0, layer.normalTerrainHeight() + 1 - bedrockDepth);
            int fluidDepth = Math.max(0, layer.fluidHeight() - layer.normalTerrainHeight());
            this.surfaceBlocks = biome == null || layer.terrainColumn() != null
                    ? null
                    : biome.generateLayersWithSlope(
                            dimension,
                            worldX,
                            worldZ,
                            rng,
                            surfaceDepth,
                            layer.normalTerrainHeight(),
                            runtime,
                            terrainContext.getSlopeStream()
                    );
            this.paletteSurfaceY = layer.normalTerrainHeight();
            this.terrainSpan = layer.terrainColumn() == null ? -1 : layer.terrainColumn().spanCount() - 1;
            this.seaBlocks = biome == null || fluidDepth == 0
                    ? null
                    : biome.generateSeaLayers(worldX, worldZ, rng, fluidDepth, runtime);
        }

        private void render() {
            for (int y = layer.renderMaxY(); y >= layer.renderMinY(); y--) {
                paint(y);
            }
        }

        private void paint(int y) {
            int sourceY = y - layer.localBaseY();
            if (sourceY == 0 && dimension.isBedrock()) {
                write(y, BEDROCK.get());
                return;
            }
            if (sourceY > layer.normalTerrainHeight()) {
                if (sourceY <= layer.fluidHeight()) {
                    write(y, HydrologyFluidLayerSelector.select(seaBlocks, layer.fluidY() - y, layer.fluidBlock(), false));
                }
                return;
            }
            if (!layer.isSolid(y)) {
                write(y, AIR.get());
                return;
            }
            paintSolid(y, sourceY);
        }

        private void paintSolid(int y, int sourceY) {
            int depth = layer.surfaceAt(y) - y;
            int sourceSurfaceY = sourceY + depth;
            if (sourceSurfaceY != paletteSurfaceY) {
                paletteSurfaceY = sourceSurfaceY;
                surfaceBlocks = null;
                ceilingBlocks = null;
            }
            if (depth == 0 && layer.surfaceBlock() != null) {
                write(y, layer.surfaceBlock());
                return;
            }
            if (terrainSpan >= 0 && underSpanCeiling(sourceY, depth)) {
                write(y, ceilingBlock(sourceY - spanCeilingY));
                return;
            }
            write(y, surfaceBlock(depth, sourceSurfaceY));
        }

        /**
         * Steps down to the terrain span holding {@code sourceY} and reports whether the block sits in the two-block
         * ceiling band of an overhang rather than under the open surface.
         */
        private boolean underSpanCeiling(int sourceY, int depth) {
            while (terrainSpan >= 0 && sourceY < layer.terrainColumn().ceiling(terrainSpan)) {
                terrainSpan--;
            }
            spanCeilingY = layer.terrainColumn().ceiling(terrainSpan);
            return terrainSpan > 0 && depth >= 2 && sourceY - spanCeilingY < 2;
        }

        private NativeBlockState ceilingBlock(int ceilingDepth) {
            if (ceilingBlocks == null && biome != null) {
                ceilingBlocks = biome.generateCeilingLayers(dimension, worldX, worldZ, rng,
                        2, spanCeilingY, runtime, null);
            }
            return ceilingBlocks != null && ceilingBlocks.hasIndex(ceilingDepth)
                    ? ceilingBlocks.get(ceilingDepth) : layer.rockBlock();
        }

        private NativeBlockState surfaceBlock(int depth, int sourceSurfaceY) {
            if (surfaceBlocks == null && biome != null) {
                surfaceBlocks = biome.generateLayersWithSlope(dimension, worldX, worldZ, rng,
                        sourceSurfaceY + 1 - bedrockDepth, sourceSurfaceY, runtime,
                        terrainContext.getSurfaceSlopeStream(sourceSurfaceY));
            }
            return surfaceBlocks != null && surfaceBlocks.hasIndex(depth)
                    ? surfaceBlocks.get(depth) : layer.rockBlock();
        }

        private void write(int y, NativeBlockState block) {
            writeBlock(output, metadata, localX, y, localZ, block);
        }
    }

    private void writeBlock(
            Hunk<NativeBlockState> output,
            MetadataCleaner metadata,
            int x,
            int y,
            int z,
            NativeBlockState block
    ) {
        metadata.clear(x, y, z);
        output.setRaw(x, y, z, block);
    }

    static final class MetadataCleaner {
        private final MantleChunk<Matter> chunk;
        private final List<MatterSlice<?>>[] slicesBySection;

        @SuppressWarnings("unchecked")
        MetadataCleaner(MantleChunk<Matter> chunk, int height) {
            this.chunk = chunk;
            slicesBySection = (List<MatterSlice<?>>[]) new List<?>[(height + 15) >> 4];
        }

        void clear(int x, int y, int z) {
            if (chunk == null) {
                return;
            }
            synchronized (chunk) {
                int sectionIndex = y >> 4;
                captureNaturalFacts(sectionIndex, x, y & 15, z);
                List<MatterSlice<?>> slices = slicesBySection[sectionIndex];
                if (slices == null) {
                    slices = resolveSlices(sectionIndex);
                    slicesBySection[sectionIndex] = slices;
                }
                for (MatterSlice<?> slice : slices) {
                    slice.set(x, y & 15, z, null);
                }
            }
        }

        private void captureNaturalFacts(int sectionIndex, int x, int y, int z) {
            Matter section = chunk.get(sectionIndex);
            if (section == null) {
                return;
            }
            MatterSlice<MatterCavern> caverns = section.getSlice(MatterCavern.class);
            MatterSlice<HydrologyCaveCell> hydrology = section.getSlice(HydrologyCaveCell.class);
            MatterCavern cavern = caverns == null ? null : caverns.get(x, y, z);
            HydrologyCaveCell cell = hydrology == null ? null : hydrology.get(x, y, z);
            if (cavern == null && cell == null) {
                return;
            }
            MatterSlice<PreObjectMatterCell> journal = section.slice(PreObjectMatterCell.class);
            PreObjectMatterCell previous = journal.get(x, y, z);
            if (cavern != null) {
                previous = previous == null ? PreObjectMatterCell.cavern(cavern) : previous.captureCavern(cavern);
            }
            if (cell != null) {
                previous = previous == null ? PreObjectMatterCell.hydrology(cell) : previous.captureHydrology(cell);
            }
            journal.set(x, y, z, previous);
        }

        private List<MatterSlice<?>> resolveSlices(int sectionIndex) {
            Matter section = chunk.get(sectionIndex);
            if (section == null) {
                return List.of();
            }
            ArrayList<MatterSlice<?>> slices = new ArrayList<>(REPLACED_METADATA.size());
            for (Class<?> type : REPLACED_METADATA) {
                MatterSlice<?> slice = section.getSlice(type);
                if (slice != null) {
                    slices.add(slice);
                }
            }
            return List.copyOf(slices);
        }
    }
}
