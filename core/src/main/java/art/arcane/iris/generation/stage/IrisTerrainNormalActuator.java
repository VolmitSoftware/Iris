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

package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineAssignedActuator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.decoration.IrisOreBands;
import art.arcane.iris.generation.decoration.OreBandsRuntime;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.generation.chunk.ColumnRunHunk;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.context.ChunkedDataCache;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import lombok.Getter;

public class IrisTerrainNormalActuator extends EngineAssignedActuator<NativeBlockState> {
    private static final BoundBlockState BEDROCK = BoundBlockState.of("BEDROCK");
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");
    private static final BoundBlockState DIRT = BoundBlockState.of("minecraft:dirt");
    private static final BoundBlockState NETHERRACK = BoundBlockState.of("minecraft:netherrack");
    private static final int INLET_SEA_LAYERS = 1;
    @Getter
    private final RNG rng;

    public IrisTerrainNormalActuator(Engine engine) {
        super(engine, "Terrain");
        rng = new RNG(engine.getSeedManager().getTerrain());
    }

    @BlockCoordinates
    @Override
    public void onActuate(int x, int z, Hunk<NativeBlockState> h, boolean multicore, ChunkContext context) {
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        paint(x, z, h, context);
        getEngine().getMetrics().getTerrain().put(stopwatch.getMilliseconds());
    }

    /**
     * Paints every column of the chunk from its top down to bedrock. Columns are walked z-major so
     * consecutive columns share the cache lines of the x-minor block buffer.
     *
     * @param x the chunk x in blocks
     * @param z the chunk z in blocks
     */
    @BlockCoordinates
    public void paint(int x, int z, Hunk<NativeBlockState> h, ChunkContext context) {
        ColumnPainter painter = new ColumnPainter(x, z, h, context);
        int width = h.getWidth();
        int depth = h.getDepth();
        for (int zf = 0; zf < depth; zf++) {
            for (int xf = 0; xf < width; xf++) {
                painter.paint(xf, zf);
            }
        }
    }

    private static IrisMaterialPalette rolePalette(WaterRole role, IrisHydrologyMaterials materials) {
        if (materials == null) {
            return null;
        }
        return switch (role) {
            case NONE -> null;
            case CHANNEL, POND, MOUTH, CASCADE, WATERFALL, INLET -> materials.getBed();
            case SHORE, POND_SHORE, DAM -> materials.getShore();
            case BANK -> materials.getBank();
        };
    }

    private static int roleDepth(WaterRole role, IrisHydrologyMaterials materials) {
        return switch (role) {
            case SHORE, POND_SHORE, DAM -> materials.getShoreDepth();
            case NONE, BANK, CHANNEL, POND, MOUTH, CASCADE, WATERFALL, INLET -> 1;
        };
    }

    private static NativeBlockState paintWaterMaterial(
            NativeBlockState layerBlock,
            IrisMaterialPalette palette,
            int paintDepth,
            int depth,
            RNG rng,
            int x,
            int y,
            int z,
            PackRuntime runtime
    ) {
        if (palette == null || depth >= paintDepth) {
            return layerBlock;
        }

        NativeBlockState painted = palette.get(rng, x, y, z, runtime);
        return painted == null ? layerBlock : painted;
    }

    public static NativeBlockState submergedSoil(NativeBlockState block) {
        if (block == null) {
            return null;
        }
        return switch (IrisProceduralBlocks.materialKey(block)) {
            case "minecraft:grass_block", "minecraft:mycelium", "minecraft:dirt_path", "minecraft:farmland" -> DIRT.get();
            case "minecraft:crimson_nylium", "minecraft:warped_nylium" -> NETHERRACK.get();
            default -> block;
        };
    }

    private final class ColumnPainter {
        private final int x;
        private final int z;
        private final Hunk<NativeBlockState> h;
        private final ChunkContext context;
        private final int chunkHeight;
        private final IrisDimension dimension;
        private final IrisData data;
        private final PackRuntime runtime;
        private final IrisComplex complex;
        private final ProceduralStream<Double> waterHeadStream;
        private final ProceduralStream<WaterRole> waterRoleStream;
        private final boolean bedrockEnabled;
        private final boolean hideOres;
        private final boolean transitionDisplaced;
        private final ChunkedDataCache<IrisBiome> biomeCache;
        private final ChunkedDataCache<IrisRegion> regionCache;
        private final ChunkedDataCache<NativeBlockState> rockCache;
        private final ChunkedDataCache<NativeBlockState> fluidCache;
        private final UpperDimensionContext upperContext;
        private final OreBandsRuntime dimensionSurfaceOres;
        private final OreBandsRuntime dimensionUndergroundOres;
        private final NativeBlockState air;
        private final NativeBlockState bedrock;
        private OreBandsRuntime biomeSurfaceOres;
        private OreBandsRuntime regionSurfaceOres;
        private OreBandsRuntime biomeUndergroundOres;
        private OreBandsRuntime regionUndergroundOres;
        private int surfaceOreTop;
        private int surfaceOreFloor;
        private int undergroundOreTop;
        private int undergroundOreFloor;
        private int columnX;
        private int columnZ;
        private NativeBlockState runState;
        private int runTop = -1;
        private int runBottom;
        private int realX;
        private int realZ;
        private IrisBiome biome;
        private int he;
        private int hf;
        private boolean submerged;
        private boolean seaFloor;
        private boolean openUnderFall;
        private int seaLayerDepth;
        private Terrain3DColumn terrainColumn;
        private int terrainSpan;
        private int layerSurfaceY;
        private int layerCeilingY;
        private boolean keepGravityAway;
        private IrisMaterialPalette rolePalette;
        private int paintDepth;
        private NativeBlockState fluid;
        private NativeBlockState rock;
        private NativeBlockState mappedSurfaceBlock;
        private int bedrockFloor;
        private KList<NativeBlockState> blocks;
        private KList<NativeBlockState> ceilingBlocks;
        private KList<NativeBlockState> fblocks;

        private ColumnPainter(int x, int z, Hunk<NativeBlockState> h, ChunkContext context) {
            this.x = x;
            this.z = z;
            this.h = h;
            this.context = context;
            chunkHeight = h.getHeight();
            dimension = getDimension();
            data = getData();
            runtime = PackRuntime.of(getEngine(), data);
            complex = getComplex();
            waterHeadStream = complex.getWaterHeadStream();
            waterRoleStream = complex.getWaterRoleStream();
            bedrockEnabled = dimension.isBedrock();
            hideOres = dimension.isHideOresForHiddenOre();
            transitionDisplaced = complex.getTransitionDisplacement() != null;
            biomeCache = context.getBiome();
            regionCache = context.getRegion();
            rockCache = context.getRock();
            fluidCache = context.getFluid();
            upperContext = getEngine().getUpperContext();
            dimensionSurfaceOres = ores(hideOres ? IrisOreBands.EMPTY : dimension.getSurfaceOreBands(), null);
            dimensionUndergroundOres = ores(hideOres ? IrisOreBands.EMPTY : dimension.getUndergroundOreBands(), null);
            air = AIR.get();
            bedrock = BEDROCK.get();
        }

        private void paint(int xf, int zf) {
            if (!beginColumn(xf, zf)) {
                return;
            }

            for (int i = Math.min(hf, chunkHeight - 1); i >= 0; i--) {
                i = paintY(i);
            }
            flush();

            if (upperContext != null) {
                paintUpper(realX, realZ);
                flush();
            }
        }

        private boolean beginColumn(int xf, int zf) {
            realX = xf + x;
            realZ = zf + z;
            biome = biomeCache.get(xf, zf);
            IrisRegion region = regionCache.get(xf, zf);
            he = Math.min(chunkHeight, context.getRoundedHeight(xf, zf));
            int waterHead = (int) Math.round(waterHeadStream.getDouble(realX, realZ));
            int surfaceFluidHeight = Math.min(chunkHeight, waterHead);
            hf = Math.max(surfaceFluidHeight, he);
            if (hf < 0) {
                return false;
            }

            WaterRole role = waterRoleStream.get(realX, realZ);
            boolean wet = role.wet();
            submerged = wet && he < surfaceFluidHeight;
            seaFloor = !wet || role == WaterRole.INLET || role == WaterRole.MOUTH;
            openUnderFall = wet && seaFloor && receivesFall(realX, realZ, waterHead);
            seaLayerDepth = role == WaterRole.INLET ? INLET_SEA_LAYERS : hf - he;
            IrisHydrologyMaterials materials = role == WaterRole.NONE || role == WaterRole.INLET ? null
                    : complex.resolveWaterMaterials(realX, realZ);
            terrainColumn = complex.terrainColumn(realX, realZ);
            terrainSpan = terrainColumn == null ? -1 : terrainColumn.spanCount() - 1;
            layerSurfaceY = he;
            layerCeilingY = 0;
            keepGravityAway = materials != null && !materials.isAllowGravityBlocks();
            rolePalette = rolePalette(role, materials);
            paintDepth = rolePalette == null ? 0 : roleDepth(role, materials);
            fluid = wet
                    ? complex.resolveWaterFluid(realX, realZ)
                    : transitionDisplaced
                    ? complex.resolveSeaFluid(realX, realZ)
                    : fluidCache.get(xf, zf);
            rock = rockCache.get(xf, zf);
            mappedSurfaceBlock = complex.getImageMapRuntime().sampleSurfaceBlock(realX, realZ);
            biomeSurfaceOres = ores(hideOres ? IrisOreBands.EMPTY : biome.getSurfaceOreBands(), biomeSurfaceOres);
            regionSurfaceOres = ores(hideOres ? IrisOreBands.EMPTY : region.getSurfaceOreBands(), regionSurfaceOres);
            biomeUndergroundOres = ores(hideOres ? IrisOreBands.EMPTY : biome.getUndergroundOreBands(), biomeUndergroundOres);
            regionUndergroundOres = ores(hideOres ? IrisOreBands.EMPTY : region.getUndergroundOreBands(), regionUndergroundOres);
            surfaceOreTop = oreTop(biomeSurfaceOres, regionSurfaceOres, dimensionSurfaceOres);
            surfaceOreFloor = oreFloor(biomeSurfaceOres, regionSurfaceOres, dimensionSurfaceOres);
            undergroundOreTop = oreTop(biomeUndergroundOres, regionUndergroundOres, dimensionUndergroundOres);
            undergroundOreFloor = oreFloor(biomeUndergroundOres, regionUndergroundOres, dimensionUndergroundOres);
            columnX = xf;
            columnZ = zf;
            bedrockFloor = bedrockEnabled ? 1 : 0;
            blocks = null;
            ceilingBlocks = null;
            fblocks = null;
            return true;
        }

        /** Paints height {@code i} and returns the height painting continues below, lower when a whole run was painted. */
        private int paintY(int i) {
            if (i == 0 && bedrockEnabled) {
                put(i, bedrock);
                return i;
            }

            if (terrainColumn != null && i <= he && !enterTerrainSpan(i)) {
                put(i, air);
                return i;
            }

            NativeBlockState ore = i <= surfaceOreTop && i >= surfaceOreFloor ? surfaceOre(realX, i, realZ) : null;
            if (ore != null) {
                put(i, ore);
                return i;
            }

            if (i > he && i <= hf) {
                paintFluid(i);
                return i;
            }

            if (i <= he) {
                return paintGround(i);
            }
            return i;
        }

        /** Moves down to the terrain span holding {@code i}; false when {@code i} lies in the air between spans. */
        private boolean enterTerrainSpan(int i) {
            while (terrainSpan >= 0 && i < terrainColumn.ceiling(terrainSpan)) {
                terrainSpan--;
                blocks = null;
                ceilingBlocks = null;
            }
            if (terrainSpan < 0 || i > terrainColumn.floor(terrainSpan)) {
                return false;
            }
            layerSurfaceY = terrainColumn.floor(terrainSpan);
            layerCeilingY = terrainColumn.ceiling(terrainSpan);
            return true;
        }

        private void paintFluid(int i) {
            int fdepth = hf - i;
            if (seaFloor && fblocks == null) {
                fblocks = biome.generateSeaLayers(realX, realZ, rng, seaLayerDepth, runtime);
            }
            put(i, HydrologyFluidLayerSelector.select(
                    fblocks,
                    fdepth,
                    fluid,
                    !seaFloor || openUnderFall
            ));
        }

        private int paintGround(int i) {
            int depth = layerSurfaceY - i;
            if (depth == 0 && mappedSurfaceBlock != null) {
                put(i, submerged && layerSurfaceY == he ? submergedSoil(mappedSurfaceBlock) : mappedSurfaceBlock);
                return i;
            }
            if (blocks == null) {
                blocks = biome.generateLayers(dimension, realX, realZ, rng,
                        layerSurfaceY + 1 - bedrockFloor, layerSurfaceY, runtime, complex);
            }

            int deepFloor = Math.max(bedrockFloor, layerCeilingY > 0 ? layerCeilingY + 2 : 0);
            if (i >= deepFloor && depth >= Math.max(blocks.size(), paintDepth)) {
                paintDeep(realX, realZ, i, deepFloor, rock);
                return deepFloor;
            }

            if (layerCeilingY > 0 && depth >= 2 && i - layerCeilingY < 2) {
                paintCeiling(i);
                return i;
            }

            paintLayer(i, depth);
            return i;
        }

        private void paintCeiling(int i) {
            if (ceilingBlocks == null) {
                ceilingBlocks = biome.generateCeilingLayers(dimension, realX, realZ, rng,
                        2, layerCeilingY, runtime, complex);
            }
            int ceilingDepth = i - layerCeilingY;
            put(i, ceilingBlocks.hasIndex(ceilingDepth)
                    ? ceilingBlocks.get(ceilingDepth) : rock);
        }

        private void paintLayer(int i, int depth) {
            NativeBlockState layerBlock = paintWaterMaterial(
                    blocks.hasIndex(depth) ? blocks.get(depth) : null,
                    rolePalette, paintDepth, depth, rng, realX, i, realZ, runtime);
            if (submerged && layerSurfaceY == he) {
                layerBlock = submergedSoil(layerBlock);
            }
            if (layerBlock != null) {
                if (keepGravityAway && IrisProceduralBlocks.isGravityAffected(layerBlock)) {
                    layerBlock = rock;
                }
                put(i, layerBlock);
                return;
            }

            NativeBlockState ore = i <= undergroundOreTop && i >= undergroundOreFloor ? undergroundOre(realX, i, realZ) : null;
            put(i, ore != null ? ore : rock);
        }

        private boolean receivesFall(int realX, int realZ, int head) {
            return fallsFrom(realX + 1, realZ, head) || fallsFrom(realX - 1, realZ, head)
                    || fallsFrom(realX, realZ + 1, head) || fallsFrom(realX, realZ - 1, head);
        }

        private boolean fallsFrom(int realX, int realZ, int head) {
            return waterRoleStream.get(realX, realZ).wet() && Math.round(waterHeadStream.getDouble(realX, realZ)) > head;
        }

        /**
         * Paints the solid run from {@code top} down to {@code floor}, which lies below every biome
         * layer, river material, mapped surface and cave ceiling of its span: only ores or rock land there.
         */
        private void paintDeep(int realX, int realZ, int top, int floor, NativeBlockState rock) {
            int bandTop = Math.min(top, Math.max(surfaceOreTop, undergroundOreTop));
            int bandFloor = Math.max(floor, Math.min(surfaceOreFloor, undergroundOreFloor));
            if (bandTop < bandFloor) {
                putRun(top, floor, rock);
                return;
            }
            if (top > bandTop) {
                putRun(top, bandTop + 1, rock);
            }
            for (int y = bandTop; y >= bandFloor; y--) {
                NativeBlockState ore = y <= surfaceOreTop && y >= surfaceOreFloor ? surfaceOre(realX, y, realZ) : null;
                if (ore == null && y <= undergroundOreTop && y >= undergroundOreFloor) {
                    ore = undergroundOre(realX, y, realZ);
                }
                put(y, ore != null ? ore : rock);
            }
            if (bandFloor > floor) {
                putRun(bandFloor - 1, floor, rock);
            }
        }

        private void put(int y, NativeBlockState state) {
            putRun(y, y, state);
        }

        private void putRun(int top, int bottom, NativeBlockState state) {
            if (runTop >= 0 && state == runState && top == runBottom - 1) {
                runBottom = bottom;
                return;
            }
            flush();
            runState = state;
            runTop = top;
            runBottom = bottom;
        }

        private void flush() {
            if (runTop < 0) {
                return;
            }
            ColumnRunHunk.fillColumnRun(h, columnX, columnZ, runBottom, runTop, runState);
            runTop = -1;
            runState = null;
        }

        private OreBandsRuntime ores(IrisOreBands bands, OreBandsRuntime previousColumn) {
            if (previousColumn != null && previousColumn.bands() == bands) {
                return previousColumn;
            }
            return runtime.oreBands(bands, rng.getSeed());
        }

        private static int oreTop(OreBandsRuntime first, OreBandsRuntime second, OreBandsRuntime third) {
            int top = Integer.MIN_VALUE;
            if (first.hasOres()) {
                top = Math.max(top, first.highestY());
            }
            if (second.hasOres()) {
                top = Math.max(top, second.highestY());
            }
            if (third.hasOres()) {
                top = Math.max(top, third.highestY());
            }
            return top;
        }

        private static int oreFloor(OreBandsRuntime first, OreBandsRuntime second, OreBandsRuntime third) {
            int floor = Integer.MAX_VALUE;
            if (first.hasOres()) {
                floor = Math.min(floor, first.lowestY());
            }
            if (second.hasOres()) {
                floor = Math.min(floor, second.lowestY());
            }
            if (third.hasOres()) {
                floor = Math.min(floor, third.lowestY());
            }
            return floor;
        }

        private NativeBlockState surfaceOre(int realX, int y, int realZ) {
            NativeBlockState ore = null;
            if (biomeSurfaceOres.contains(y)) {
                ore = biomeSurfaceOres.generate(realX, y, realZ, rng);
            }
            if (ore == null && regionSurfaceOres.contains(y)) {
                ore = regionSurfaceOres.generate(realX, y, realZ, rng);
            }
            if (ore == null && dimensionSurfaceOres.contains(y)) {
                ore = dimensionSurfaceOres.generate(realX, y, realZ, rng);
            }
            return ore;
        }

        private NativeBlockState undergroundOre(int realX, int y, int realZ) {
            NativeBlockState ore = null;
            if (biomeUndergroundOres.contains(y)) {
                ore = biomeUndergroundOres.generate(realX, y, realZ, rng);
            }
            if (ore == null && regionUndergroundOres.contains(y)) {
                ore = regionUndergroundOres.generate(realX, y, realZ, rng);
            }
            if (ore == null && dimensionUndergroundOres.contains(y)) {
                ore = dimensionUndergroundOres.generate(realX, y, realZ, rng);
            }
            return ore;
        }

        private void paintUpper(int realX, int realZ) {
            UpperDimensionContext.Column upperColumn = upperContext.sampleColumn(realX, realZ);
            int upperSurfaceY = upperColumn.surfaceY();
            if (upperSurfaceY >= chunkHeight - 1) {
                return;
            }

            IrisBiome upperBiome = upperContext.getUpperBiome(realX, realZ);
            NativeBlockState upperRock = upperContext.getRockBlock(realX, realZ);
            NativeBlockState upperMappedSurface = upperContext.getSurfaceBlock(realX, realZ);
            KList<NativeBlockState> upperBlocks = null;
            int paletteSourceY = -1;

            for (int y = chunkHeight - 1; y >= upperSurfaceY; y--) {
                if (y == chunkHeight - 1 && bedrockEnabled) {
                    put(y, bedrock);
                    continue;
                }
                if (!upperColumn.isSolid(y)) {
                    put(y, air);
                    continue;
                }
                int faceY = upperColumn.faceY(y);
                int sourceSurfaceY = upperColumn.height() - 1 - faceY;
                if (sourceSurfaceY != paletteSourceY) {
                    paletteSourceY = sourceSurfaceY;
                    upperBlocks = null;
                }
                if (y == faceY && upperMappedSurface != null) {
                    put(y, upperMappedSurface);
                    continue;
                }
                int depthFromFace = y - faceY;
                if (upperBlocks == null && upperBiome != null) {
                    upperBlocks = upperBiome.generateLayersWithSlope(upperContext.getDimension(),
                            realX, realZ, rng, sourceSurfaceY + 1 - (bedrockEnabled ? 1 : 0), sourceSurfaceY,
                            runtime.scopeFor(upperContext.getData()), upperContext.getSurfaceSlopeStream(sourceSurfaceY));
                }
                if (upperBlocks != null && upperBlocks.hasIndex(depthFromFace)) {
                    put(y, upperBlocks.get(depthFromFace));
                } else {
                    put(y, upperRock);
                }
            }
        }
    }
}

