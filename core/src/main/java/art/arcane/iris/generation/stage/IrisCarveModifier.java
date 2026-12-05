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

import art.arcane.iris.generation.decoration.DecorationColumn;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.generation.subterrain.SubterrainSurfaceMaterials;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.iris.generation.mantle.CarveOwnership;
import art.arcane.iris.generation.mantle.CaveCeilingMask;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.mantle.TerrainMatterView;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.PaletteLayerRuntime;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveStorage;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.chunk.ColumnExtent;
import art.arcane.iris.generation.chunk.ColumnReadHunk;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.slices.MarkerMatter;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import lombok.Data;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.HashMap;
import java.util.Map;

public final class IrisCarveModifier extends EngineAssignedModifier<NativeBlockState> {
    private static final byte LIQUID_FLUID = 1;
    private static final ThreadLocal<IrisCarveScratch> SCRATCH = ThreadLocal.withInitial(IrisCarveScratch::new);
    private static final MatterCavern BASIC_CAVERN = new MatterCavern(true, "", (byte) 0);
    private final RNG rng;
    private final long caveBlendSeed;
    private final NativeBlockState AIR = BlockStates.getState("CAVE_AIR");
    private final NativeBlockState LAVA = BlockStates.getState("LAVA");
    private final IrisDecorantActuator decorant;

    public IrisCarveModifier(Engine engine) {
        super(engine, "Carve");
        caveBlendSeed = getEngine().getSeedManager().getCarve();
        rng = new RNG(caveBlendSeed);
        decorant = new IrisDecorantActuator(engine);
    }

    @Override
    @ChunkCoordinates
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch caveStopwatch = PrecisionStopwatch.start();
        Mantle<Matter> mantle = getEngine().getMantle().getMantle();
        CaveInputs resolverState = CaveInputs.forTerrainChunk(getEngine(), x, z);
        IrisCarveScratch scratch = SCRATCH.get();
        scratch.reset();
        Long2ObjectOpenHashMap<IrisBiome> caveBiomeCache = scratch.caveBiomeCache;
        CarveWallBuffer walls = scratch.walls;
        CarveColumnMask[] columnMasks = scratch.columnMasks;
        CarveColumnMask[] boundaryMasks = scratch.boundaryMasks;
        int[] surfaceHeights = scratch.surfaceHeights;
        Map<String, IrisBiome> customBiomeCache = scratch.customBiomeCache;
        UpperDimensionContext upperCtx = getEngine().getUpperContext();
        boolean protectUpper = upperCtx != null && !getEngine().getDimension().isUpperDimensionCarving();
        int[] upperSurfaceHeights = protectUpper ? scratch.getOrCreateUpperSurfaceHeights() : null;
        DimensionStackContext stackContext = getEngine().getDimensionStackContext();
        DimensionStackLayout[] stackLayouts = stackContext == null ? null : new DimensionStackLayout[256];
        Terrain3DColumn[] terrainColumns = resolverState.complex.hasTerrain3D() ? new Terrain3DColumn[256] : null;
        int chunkBlockX = PowerOfTwoCoordinates.chunkToBlock(x);
        int chunkBlockZ = PowerOfTwoCoordinates.chunkToBlock(z);
        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            surfaceHeights[columnIndex] = context.getRoundedHeight(localX, localZ);
            if (terrainColumns != null) {
                terrainColumns[columnIndex] = resolverState.complex.terrainColumn(chunkBlockX + localX, chunkBlockZ + localZ);
            }
            if (protectUpper) {
                int worldX = localX + chunkBlockX;
                int worldZ = localZ + chunkBlockZ;
                upperSurfaceHeights[columnIndex] = upperCtx.getEffectiveSurfaceY(worldX, worldZ);
            }
            if (stackLayouts != null) {
                stackLayouts[columnIndex] = context.getDimensionStackLayout(localX, localZ);
            }
        }

        MantleChunk<Matter> mantleChunk = mantle.useChunk(x, z);
        try {
            PrecisionStopwatch resolveStopwatch = PrecisionStopwatch.start();
            CaveTerrainSnapshot terrain = CaveTerrainSnapshot.capture(mantleChunk, x, z);
            if (context != null) {
                context.setCaveTerrain(terrain);
            }
            int worldHeightSpan = getEngine().getWorld().maxHeight() - getEngine().getWorld().minHeight();
            int caveLavaHeight = getEngine().getDimension().getCaveLavaHeight();
            SubterrainPlanner subterrainPlanner = resolverState.complex.getSubterrainPlanner();
            boolean subterrain = subterrainPlanner != null && !subterrainPlanner.isEmpty();
            CarveResolutionContext resolutionContext = new CarveResolutionContext(
                    output,
                    context,
                    scratch,
                    columnMasks,
                    upperSurfaceHeights,
                    stackLayouts,
                    terrainColumns,
                    worldHeightSpan,
                    caveLavaHeight,
                    chunkBlockX,
                    chunkBlockZ,
                    getEngine().getWorld().minHeight(),
                    resolverState.complex,
                    subterrainPlanner == null ? null : subterrainPlanner.chunkSampler(x, z),
                    subterrain ? caveCeilings(resolverState.complex, x, z) : null
            );
            CarveResolver carveResolver = new CarveResolver(resolutionContext);
            terrain.forEachCell(carveResolver::apply);
            if (scratch.customCaveBiomePresent) {
                addInternalWallsFromMantle(terrain, walls, columnMasks);
            } else {
                collectInternalWalls(scratch.wallMasks, columnMasks);
            }
            addCrossChunkBoundaryWalls(mantle, terrain, walls, boundaryMasks, x, z, surfaceHeights);
            getEngine().getMetrics().getCarveResolve().put(resolveStopwatch.getMilliseconds());

            PrecisionStopwatch applyStopwatch = PrecisionStopwatch.start();
            try {
                CaveBiomeLookup caveBiomes = new CaveBiomeLookup(resolverState, caveBlendSeed, caveBiomeCache, customBiomeCache);
                WallPainter painter = new WallPainter(output, terrain, caveBiomes, surfaceHeights, getData(), chunkBlockX, chunkBlockZ);
                if (!scratch.customCaveBiomePresent) {
                    paintInternalWalls(painter, scratch.wallMasks, boundaryMasks);
                }
                walls.forEach(painter);

                paintZones(new CaveZonePainter(output, terrain, caveBiomes, scratch.layers, rng, AIR), columnMasks,
                        boundaryMasks, walls);

                // Surface-break carving must not leave an ore cap suspended across the opening.
                clearUnsupportedSurfaceOres(output, surfaceHeights, columnMasks, boundaryMasks,
                        CaveCeilingMask.ready(context.waterRaster(), x, z), AIR);
                restoreSubterrainSolids(output, x, z, false, (worldX, y, worldZ) -> terrain.hydrology(worldX & 15, y, worldZ & 15));
            } finally {
                getEngine().getMetrics().getCarveApply().put(applyStopwatch.getMilliseconds());
            }
        } finally {
            getEngine().getMetrics().getCave().put(caveStopwatch.getMilliseconds());
            mantleChunk.release();
            scratch.releaseReferences();
        }
    }

    /** Paints every carved column, then the boundary columns a neighbouring chunk's carve reached into. */
    private static void paintZones(CaveZonePainter zones, CarveColumnMask[] columnMasks, CarveColumnMask[] boundaryMasks,
                                   CarveWallBuffer walls) {
        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            zones.paintColumn(columnMasks[columnIndex], columnIndex);
        }

        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            if (boundaryMasks[columnIndex].isEmpty() || !columnMasks[columnIndex].isEmpty()) {
                continue;
            }
            zones.paintBoundaryColumn(boundaryMasks[columnIndex], walls, columnIndex);
        }
    }

    static void clearUnsupportedSurfaceOres(Hunk<NativeBlockState> output, int[] surfaceHeights, CarveColumnMask[] columnMasks,
                                            CarveColumnMask[] boundaryMasks, ChunkWaterRaster water, NativeBlockState air) {
        for (int columnIndex = 0; columnIndex < surfaceHeights.length; columnIndex++) {
            int surfaceY = surfaceHeights[columnIndex];
            if (surfaceY <= 0 || surfaceY >= output.getHeight()) {
                continue;
            }
            int belowY = surfaceY - 1;
            if (!columnMasks[columnIndex].contains(belowY) && !boundaryMasks[columnIndex].contains(belowY)) {
                continue;
            }
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            if (surfaceY > water.caveCeiling(localX, localZ)) {
                continue;
            }
            if (isUnsupportedSurfaceOre(output.getRaw(localX, surfaceY, localZ), output.getRaw(localX, belowY, localZ))) {
                output.setRaw(localX, surfaceY, localZ, air);
            }
        }
    }

    public void preserveSubterrain(int blockX, int blockZ, Hunk<NativeBlockState> output) {
        SubterrainPlanner planner = getComplex().getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return;
        }
        int minimumY = getEngine().getWorld().minHeight();
        SubterrainSurfaceMaterials materials = subterrainMaterials(planner, blockX >> 4, blockZ >> 4);
        int[] caveCeilings = caveCeilings(getComplex(), blockX >> 4, blockZ >> 4);
        MantleChunk<Matter> chunk = getEngine().getMantle().getMantle().useChunk(blockX >> 4, blockZ >> 4);
        try {
            preserveSubterrain(planner, materials, caveCeilings, minimumY, blockX, blockZ, output,
                    (worldX, y, worldZ) -> HydrologyCaveStorage.getIfPresent(chunk, worldX, y, worldZ));
        } finally {
            chunk.release();
        }
    }

    private void preserveSubterrain(SubterrainPlanner planner, SubterrainSurfaceMaterials materials, int[] caveCeilings,
                                    int minimumY, int blockX, int blockZ, Hunk<NativeBlockState> output, HydrologyCells hydrology) {
        SubterrainRasterizer.rasterize(planner, blockX >> 4, blockZ >> 4, (worldX, worldY, worldZ, cell) -> {
            int y = worldY - minimumY;
            if (y <= 0 || y >= output.getHeight()) {
                return;
            }
            int x = worldX & 15;
            int z = worldZ & 15;
            if (!cell.solid() && caveCeilings != null && y > caveCeilings[PowerOfTwoCoordinates.packLocal16(x, z)]) {
                return;
            }
            if (hydrology.at(worldX, y, worldZ) != null) {
                return;
            }
            NativeBlockState existing = output.getRaw(x, y, z);
            if (cell.solid() && !cell.room().reservedSolid() && (existing == null || !existing.isSolid())) {
                return;
            }
            if (materials.retainsFloorSupport(worldX, worldY, worldZ, cell, existing)) {
                return;
            }
            NativeBlockState planned = materials.state(worldX, worldY, worldZ, cell);
            if (cell.solid() || cell.room().reservedPassage() || cell.fluid() && (existing == null || BlockStates.isAir(existing) || BlockStates.isFluid(existing))) {
                output.setRaw(x, y, z, planned);
            } else {
                output.setRaw(x, y, z, IrisProceduralBlocks.normalizeWaterlogging(existing, cell.kind() == SubterrainCell.Kind.WATER ? planned : null, true));
            }
        });
    }

    static int[] caveCeilings(IrisComplex complex, int chunkX, int chunkZ) {
        int[] ceilings = new int[256];
        return CaveCeilingMask.fill(chunkX, chunkZ, complex.getHydrologyRuntime()::raster,
                new int[CaveCeilingMask.FIELD * CaveCeilingMask.FIELD], ceilings) ? ceilings : null;
    }

    private void restoreSubterrainSolids(Hunk<NativeBlockState> output, int chunkX, int chunkZ, boolean preserveFloorSupports,
                                         HydrologyCells hydrology) {
        SubterrainPlanner planner = getComplex().getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return;
        }
        int minimumY = getEngine().getWorld().minHeight();
        SubterrainSurfaceMaterials materials = subterrainMaterials(planner, chunkX, chunkZ);
        SubterrainRasterizer.rasterize(planner, chunkX, chunkZ, (worldX, worldY, worldZ, cell) -> {
            int y = worldY - minimumY;
            if (!cell.solid() || y <= 0 || y >= output.getHeight()) {
                return;
            }
            if (hydrology.at(worldX, y, worldZ) != null) {
                return;
            }
            NativeBlockState existing = output.getRaw(worldX & 15, y, worldZ & 15);
            if (preserveFloorSupports && materials.retainsFloorSupport(worldX, worldY, worldZ, cell, existing)) {
                return;
            }
            if (cell.room().reservedSolid() || existing != null && existing.isSolid()) {
                output.setRaw(worldX & 15, y, worldZ & 15, materials.state(worldX, worldY, worldZ, cell));
            }
        });
    }

    private SubterrainSurfaceMaterials subterrainMaterials(SubterrainPlanner planner, int chunkX, int chunkZ) {
        int blockX = chunkX << 4;
        int blockZ = chunkZ << 4;
        return new SubterrainSurfaceMaterials(planner,
                planner.plansForBounds(blockX - 1, blockZ - 1, blockX + 16, blockZ + 16),
                getEngine().getDimension(), getComplex(), PackRuntime.of(getEngine()), rng, getEngine().getWorld().minHeight());
    }

    static boolean hasExplicitCarveIntent(MatterCavern cavern) {
        return cavern != null && (isFluidIntent(cavern) || cavern.isLava() || cavern.getLiquid() == 3);
    }

    static boolean isFluidIntent(MatterCavern cavern) {
        return cavern != null && cavern.getLiquid() == LIQUID_FLUID;
    }

    static boolean shouldPreserveExistingFluid(MatterCavern cavern, NativeBlockState current) {
        return BlockStates.isFluid(current) && !hasExplicitCarveIntent(cavern);
    }

    static boolean usesDefaultLava(int caveLavaHeight, int y) {
        return y <= caveLavaHeight;
    }

    static boolean shouldSkipEmptyCarve(NativeBlockState current, boolean explicitCarveIntent) {
        return !explicitCarveIntent && (current == null || current.isAir());
    }

    static boolean isUnsupportedSurfaceOre(NativeBlockState surface, NativeBlockState below) {
        return BlockStates.isOre(surface) && !BlockStates.isSolid(below);
    }

    static NativeBlockState resolveExplicitCarveState(MatterCavern cavern, NativeBlockState fluid,
                                                        NativeBlockState lava, NativeBlockState air) {
        if (cavern == null) {
            return null;
        }
        if (isFluidIntent(cavern)) {
            return fluid;
        }
        if (cavern.isLava()) {
            return lava;
        }
        return cavern.getLiquid() == 3 ? air : null;
    }

    static CarveOwnership.Owner carveOwner(HydrologyCaveCell hydrology, SubterrainCell feature, Terrain3DColumn naturalTerrain, int y) {
        return CarveOwnership.resolve(
                hydrology != null,
                CarveOwnership.subterrainClaims(feature),
                naturalTerrain != null && y >= naturalTerrain.minY() && y < naturalTerrain.topY() && !naturalTerrain.isSolid(y)
        );
    }

    static NativeBlockState sealGuardState(NativeBlockState current, NativeBlockState rock) {
        if (BlockStates.isFluid(current) || BlockStates.isWaterLogged(current)) {
            return normalizeWaterlogging(current, null);
        }
        if (rock != null && (BlockStates.isAir(current) || !current.isSolid() || IrisProceduralBlocks.isGravityAffected(current))) {
            return rock;
        }
        return normalizeWaterlogging(current, null);
    }

    static MatterCavern composeCavern(MatterCavern baseline, HydrologyCaveCell hydrology) {
        return hydrology == null ? baseline : hydrology.asCavern();
    }

    static NativeBlockState resolveHydrologyState(
            HydrologyCaveCell hydrology,
            NativeBlockState current,
            NativeBlockState fluid,
            NativeBlockState air
    ) {
        if (hydrology == null) {
            return null;
        }
        return switch (hydrology.action()) {
            case WET_SOURCE, POOL_SOURCE, SPRING_SOURCE -> fluid;
            case DRY_AIR -> air;
            case SEAL_GUARD -> normalizeWaterlogging(current, null);
        };
    }

    static NativeBlockState normalizeWaterlogging(NativeBlockState state, NativeBlockState resultingFluid) {
        if (state == null || BlockStates.isFluid(state) || !IrisProceduralBlocks.hasProperty(state, "waterlogged")) {
            return state;
        }
        String target = resultingFluid != null && resultingFluid.isWater() ? "true" : "false";
        if (target.equals(IrisProceduralBlocks.propertyValue(state, "waterlogged"))) {
            return state;
        }
        return state.withProperty("waterlogged", target);
    }

    static NativeBlockState normalizeHydrologyWaterlogging(
            NativeBlockState state,
            MatterCavern baseline,
            HydrologyCaveCell hydrology,
            NativeBlockState columnFluid
    ) {
        if (hydrology == null) {
            return state;
        }
        MatterCavern composed = composeCavern(baseline, hydrology);
        NativeBlockState resultingFluid = isFluidIntent(composed) ? columnFluid : null;
        return normalizeWaterlogging(state, resultingFluid);
    }

    private final class CarveResolver {
        private final CarveResolutionContext context;

        private CarveResolver(CarveResolutionContext context) {
            this.context = context;
        }

        private void apply(
                int x,
                int y,
                int z,
                MatterCavern baseline,
                HydrologyCaveCell hydrology
        ) {
            if (y >= context.worldHeightSpan() || y <= 0) {
                return;
            }

            int localX = x & 15;
            int localZ = z & 15;
            int columnIndex = PowerOfTwoCoordinates.packLocal16(localX, localZ);
            SubterrainCell feature = sampleSubterrain(localX, y, localZ);
            CarveOwnership.Owner owner = carveOwner(hydrology, feature,
                    context.terrainColumns() == null ? null : context.terrainColumns()[columnIndex], y);
            if (owner == CarveOwnership.Owner.SUBTERRAIN) {
                placeSubterrain(feature, localX, y, localZ, columnIndex);
                return;
            }
            if (hydrology != null && hydrology.action() == HydrologyCaveAction.SEAL_GUARD) {
                sealGuard(localX, y, localZ);
                return;
            }
            if (hostProtects(columnIndex, y) || owner == CarveOwnership.Owner.NATURAL_OPENING) {
                return;
            }
            carve(localX, y, localZ, columnIndex, baseline, hydrology);
        }

        private SubterrainCell sampleSubterrain(int localX, int y, int localZ) {
            return context.subterrainSampler() == null ? SubterrainCell.OUTSIDE
                    : context.subterrainSampler().sampleCandidates(context.chunkBlockX() + localX, y + context.minimumY(),
                    context.chunkBlockZ() + localZ);
        }

        private void placeSubterrain(SubterrainCell feature, int localX, int y, int localZ, int columnIndex) {
            if (!feature.solid() && context.caveCeilings() != null && y > context.caveCeilings()[columnIndex]) {
                return;
            }
            context.output().setRaw(localX, y, localZ, SubterrainRasterizer.state(feature));
            if (!feature.carve()) {
                return;
            }
            context.columnMasks()[columnIndex].add(y);
            if (!feature.room().biome().isEmpty()) {
                context.scratch().customCaveBiomePresent = true;
            }
        }

        private void sealGuard(int localX, int y, int localZ) {
            NativeBlockState unsealed = context.output().getRaw(localX, y, localZ);
            NativeBlockState sealed = sealGuardState(unsealed, context.chunkContext().getRock().get(localX, localZ));
            if (sealed != unsealed) {
                context.output().setRaw(localX, y, localZ, sealed);
            }
        }

        /**
         * Whether an upper dimension's surface or a stacked layer's host features own this cell.
         */
        private boolean hostProtects(int columnIndex, int y) {
            return context.upperSurfaceHeights() != null && y >= context.upperSurfaceHeights()[columnIndex]
                    || context.stackLayouts() != null && context.stackLayouts()[columnIndex].isHostFeatureProtectedY(y);
        }

        private void carve(int localX, int y, int localZ, int columnIndex, MatterCavern baseline, HydrologyCaveCell hydrology) {
            NativeBlockState current = context.output().getRaw(localX, y, localZ);
            MatterCavern cavern = composeCavern(baseline, hydrology);
            if (cavern == null || shouldPreserveExistingFluid(cavern, current)) {
                return;
            }

            context.columnMasks()[columnIndex].add(y);
            if (!cavern.getCustomBiome().isEmpty()) {
                context.scratch().customCaveBiomePresent = true;
            }

            boolean explicitCarveIntent = hasExplicitCarveIntent(cavern);
            if (shouldSkipEmptyCarve(current, explicitCarveIntent)) {
                return;
            }

            NativeBlockState fluid = isFluidIntent(cavern) ? caveFluid(hydrology, localX, localZ) : null;
            context.output().setRaw(localX, y, localZ, carvedState(cavern, hydrology, current, fluid, explicitCarveIntent, y));
        }

        private NativeBlockState caveFluid(HydrologyCaveCell hydrology, int localX, int localZ) {
            if (hydrology == null) {
                return context.chunkContext().getFluid().get(localX, localZ);
            }
            return context.complex().resolveCaveCellFluid(
                    hydrology.fluidProfileKey(),
                    context.chunkBlockX() + localX,
                    context.chunkBlockZ() + localZ
            );
        }

        private NativeBlockState carvedState(MatterCavern cavern, HydrologyCaveCell hydrology, NativeBlockState current,
                                             NativeBlockState fluid, boolean explicitCarveIntent, int y) {
            if (hydrology != null) {
                return resolveHydrologyState(hydrology, current, fluid, AIR);
            }
            if (explicitCarveIntent) {
                return resolveExplicitCarveState(cavern, fluid, LAVA, AIR);
            }
            return usesDefaultLava(context.caveLavaHeight(), y) ? LAVA : AIR;
        }
    }

    private record CarveResolutionContext(
            Hunk<NativeBlockState> output,
            ChunkContext chunkContext,
            IrisCarveScratch scratch,
            CarveColumnMask[] columnMasks,
            int[] upperSurfaceHeights,
            DimensionStackLayout[] stackLayouts,
            Terrain3DColumn[] terrainColumns,
            int worldHeightSpan,
            int caveLavaHeight,
            int chunkBlockX,
            int chunkBlockZ,
            int minimumY,
            IrisComplex complex,
            SubterrainPlanner.ChunkSampler subterrainSampler,
            int[] caveCeilings
    ) {
    }

    static void collectInternalWalls(CarveColumnMask[] wallMasks, CarveColumnMask[] columnMasks) {
        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            int localX = columnIndex >> 4;
            int localZ = columnIndex & 15;
            wallMasks[columnIndex].collectWalls(
                    columnMasks[columnIndex],
                    localZ > 0 ? columnMasks[columnIndex - 1] : null,
                    localZ < 15 ? columnMasks[columnIndex + 1] : null,
                    localX > 0 ? columnMasks[columnIndex - 16] : null,
                    localX < 15 ? columnMasks[columnIndex + 16] : null
            );
        }
    }

    private static void paintInternalWalls(WallPainter painter, CarveColumnMask[] wallMasks, CarveColumnMask[] boundaryMasks) {
        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            CarveColumnMask wallMask = wallMasks[columnIndex];
            if (wallMask.isEmpty()) {
                continue;
            }
            int localX = columnIndex >> 4;
            int localZ = columnIndex & 15;
            CarveColumnMask boundaryMask = boundaryMasks[columnIndex];
            for (int yy = wallMask.nextSetBit(0); yy >= 0; yy = wallMask.nextSetBit(yy + 1)) {
                if (!boundaryMask.contains(yy)) {
                    painter.accept(localX, yy, localZ, BASIC_CAVERN);
                }
            }
        }
    }

    private final class WallPainter implements CarveWallBuffer.Consumer {
        private final Hunk<NativeBlockState> output;
        private final CaveTerrainSnapshot terrain;
        private final CaveInputs inputs;
        private final CaveBiomeLookup biomes;
        private final int[] surfaceHeights;
        private final IrisData data;
        private final int chunkBlockX;
        private final int chunkBlockZ;
        private final PackRuntime wallRuntime;
        private IrisBiomePaletteLayer lastWall;
        private PaletteLayerRuntime lastWallRuntime;

        private WallPainter(Hunk<NativeBlockState> output, CaveTerrainSnapshot terrain, CaveBiomeLookup biomes,
                            int[] surfaceHeights, IrisData data, int chunkBlockX, int chunkBlockZ) {
            this.output = output;
            this.terrain = terrain;
            this.inputs = biomes.inputs();
            this.biomes = biomes;
            this.surfaceHeights = surfaceHeights;
            this.data = data;
            this.chunkBlockX = chunkBlockX;
            this.chunkBlockZ = chunkBlockZ;
            this.wallRuntime = inputs.runtime.scopeFor(data);
        }

        @Override
        public void accept(int localX, int yy, int localZ, MatterCavern cavern) {
            HydrologyCaveCell hydrology = terrain.hydrology(localX, yy, localZ);
            int worldX = localX + chunkBlockX;
            int worldZ = localZ + chunkBlockZ;
            if (hydrology != null || inputs.cells.cell(worldX, yy, worldZ).owned()
                    || yy >= surfaceHeights[PowerOfTwoCoordinates.packLocal16(localX, localZ)] || !BlockStates.isSolid(output.getRaw(localX, yy, localZ))) {
                return;
            }
            String customBiome = cavern.getCustomBiome();
            IrisBiome biome = customBiome.isEmpty()
                    ? biomes.caveBiome(worldX, yy, worldZ)
                    : biomes.customBiome(customBiome);
            if (biome == null) {
                return;
            }
            IrisBiomePaletteLayer wallLayer = biome.getWall();
            NativeBlockState wall = wallLayer.get(rng, 0, worldX, yy, worldZ, wallLayerRuntime(wallLayer));
            if (wall != null) {
                output.setRaw(localX, yy, localZ, wall);
            }
        }

        private PaletteLayerRuntime wallLayerRuntime(IrisBiomePaletteLayer wallLayer) {
            if (wallLayer != lastWall) {
                lastWall = wallLayer;
                lastWallRuntime = wallRuntime.paletteLayer(wallLayer);
            }
            return lastWallRuntime;
        }
    }

    private void addInternalWallsFromMantle(CaveTerrainSnapshot terrain, CarveWallBuffer walls, CarveColumnMask[] columnMasks) {
        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            CarveColumnMask columnMask = columnMasks[columnIndex];
            if (columnMask.isEmpty()) {
                continue;
            }

            int localX = columnIndex >> 4;
            int localZ = columnIndex & 15;
            int yy = columnMask.nextSetBit(0);
            while (yy >= 0) {
                MatterCavern cavern = terrain.composedCavern(localX, yy, localZ);
                if (cavern != null) {
                    if (localZ < 15 && terrain.composedCavern(localX, yy, localZ + 1) == null) {
                        walls.put(localX, yy, localZ + 1, cavern);
                    }
                    if (localX < 15 && terrain.composedCavern(localX + 1, yy, localZ) == null) {
                        walls.put(localX + 1, yy, localZ, cavern);
                    }
                    if (localZ > 0 && terrain.composedCavern(localX, yy, localZ - 1) == null) {
                        walls.put(localX, yy, localZ - 1, cavern);
                    }
                    if (localX > 0 && terrain.composedCavern(localX - 1, yy, localZ) == null) {
                        walls.put(localX - 1, yy, localZ, cavern);
                    }
                }
                yy = columnMask.nextSetBit(yy + 1);
            }
        }
    }

    private void addCrossChunkBoundaryWalls(
            Mantle<Matter> mantle,
            CaveTerrainSnapshot terrain,
            CarveWallBuffer walls,
            CarveColumnMask[] boundaryMasks,
            int chunkX,
            int chunkZ,
            int[] surfaceHeights
    ) {
        int baseX = PowerOfTwoCoordinates.chunkToBlock(chunkX);
        int baseZ = PowerOfTwoCoordinates.chunkToBlock(chunkZ);
        int maxSurfaceY = 0;
        for (int index = 0; index < surfaceHeights.length; index++) {
            if (surfaceHeights[index] > maxSurfaceY) {
                maxSurfaceY = surfaceHeights[index];
            }
        }
        int maxY = Math.min(getEngine().getWorld().maxHeight() - getEngine().getWorld().minHeight() - 1, maxSurfaceY + 1);
        if (maxY < 1) {
            return;
        }

        MantleChunk<Matter> west = existingMantleChunk(mantle, chunkX - 1, chunkZ);
        MantleChunk<Matter> east = existingMantleChunk(mantle, chunkX + 1, chunkZ);
        MantleChunk<Matter> north = existingMantleChunk(mantle, chunkX, chunkZ - 1);
        MantleChunk<Matter> south = existingMantleChunk(mantle, chunkX, chunkZ + 1);
        if (west == null && east == null && north == null && south == null) {
            return;
        }

        int height = maxY + 1;
        MatterCavern[] fromWest = west == null ? null : TerrainMatterView.getComposedFace(west, TerrainMatterView.Face.EAST, height);
        MatterCavern[] fromEast = east == null ? null : TerrainMatterView.getComposedFace(east, TerrainMatterView.Face.WEST, height);
        MatterCavern[] fromNorth = north == null ? null : TerrainMatterView.getComposedFace(north, TerrainMatterView.Face.SOUTH, height);
        MatterCavern[] fromSouth = south == null ? null : TerrainMatterView.getComposedFace(south, TerrainMatterView.Face.NORTH, height);
        for (int yy = 1; yy <= maxY; yy++) {
            for (int offset = 0; offset < 16; offset++) {
                int index = yy * 16 + offset;
                if (west != null) {
                    tryAddBoundaryWall(terrain.composedCavern(0, yy, offset), fromWest[index], walls, boundaryMasks, 0, yy, offset);
                }
                if (east != null) {
                    tryAddBoundaryWall(terrain.composedCavern(15, yy, offset), fromEast[index], walls, boundaryMasks, 15, yy, offset);
                }
                if (north != null) {
                    tryAddBoundaryWall(terrain.composedCavern(offset, yy, 0), fromNorth[index], walls, boundaryMasks, offset, yy, 0);
                }
                if (south != null) {
                    tryAddBoundaryWall(terrain.composedCavern(offset, yy, 15), fromSouth[index], walls, boundaryMasks, offset, yy, 15);
                }
            }
        }
    }

    private void tryAddBoundaryWall(
            MatterCavern current,
            MatterCavern neighbor,
            CarveWallBuffer walls,
            CarveColumnMask[] boundaryMasks,
            int localX,
            int yy,
            int localZ
    ) {
        if (current != null || neighbor == null) {
            return;
        }
        walls.put(localX, yy, localZ, neighbor);
        int columnIndex = PowerOfTwoCoordinates.packLocal16(localX, localZ);
        boundaryMasks[columnIndex].add(yy);
    }

    private MantleChunk<Matter> existingMantleChunk(Mantle<Matter> mantle, int chunkX, int chunkZ) {
        TectonicPlate<Matter> plate = mantle.getLoadedRegion(chunkX >> 5, chunkZ >> 5);
        if (plate == null || plate.isClosed()) {
            return null;
        }
        return plate.get(chunkX & 31, chunkZ & 31);
    }

    /**
     * 1-in-16 marker roll from a SplitMix64 finalizer over (carve seed, block position, salt).
     * Deterministic per seed and position, thread-order independent, allocation free.
     */
    private boolean markerRoll(int x, int y, int z, long salt) {
        long h = (getEngine().getSeedManager().getCarve() + salt) ^ BlockPosition.toLong(x, y, z);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h & 15L) == 0L;
    }

    public void decorateNaturalCaves(int blockX, int blockZ, Hunk<NativeBlockState> output, ChunkContext context) {
        Mantle<Matter> mantle = getEngine().getMantle().getMantle();
        CaveTerrainSnapshot terrain = context == null ? null : context.getCaveTerrain();
        if (context != null) {
            context.setCaveTerrain(null);
        }
        if (terrain == null || !terrain.covers(blockX >> 4, blockZ >> 4)) {
            MantleChunk<Matter> chunk = mantle.useChunk(blockX >> 4, blockZ >> 4);
            try {
                terrain = CaveTerrainSnapshot.capture(chunk, blockX >> 4, blockZ >> 4);
            } finally {
                chunk.release();
            }
        }
        CaveInputs resolver = CaveInputs.forContentChunk(getEngine(), blockX >> 4, blockZ >> 4);
        boolean caveFloorMarkers = getDimension().hasUndergroundSpawners(getEngine());
        CaveBiomeLookup caveBiomes = caveBiomesFor(resolver);
        int width = output.getWidth();
        int depth = output.getDepth();
        int height = output.getHeight();
        ColumnExtent extent = output instanceof ColumnExtent columnExtent ? columnExtent : null;
        SolidMemo solids = new SolidMemo();
        ColumnWindow column = new ColumnWindow(output, height);
        DecorationColumn decorationColumn = new DecorationColumn(output);
        for (int localX = 0; localX < width; localX++) {
            for (int localZ = 0; localZ < depth; localZ++) {
                int worldX = blockX + localX;
                int worldZ = blockZ + localZ;
                int floor = -1;
                int top = extent == null ? height - 1 : extent.highestStoredY(localX, localZ);
                column.begin(localX, localZ, top);
                boolean previousKnown = false;
                boolean previousSolid = false;
                for (int y = 1; y < height; y++) {
                    if (y > top) {
                        break;
                    }
                    boolean solid = solids.test(column.get(y));
                    boolean decorated = false;
                    if (solid) {
                        if (floor >= 0) {
                            CaveZone zone = new CaveZone();
                            zone.setFloor(floor);
                            zone.setCeiling(y - 1);
                            SubterrainCell floorCell = zone.isValid(resolver.height)
                                    ? resolver.cells.cell(worldX, floor, worldZ) : null;
                            if (floorCell != null && (floorCell.occupied()
                                    || !isNaturalTerrainOpening(resolver.complex, worldX, floor, worldZ, context))) {
                                if (caveFloorMarkers && markerRoll(worldX, zone.floor, worldZ, 0xC2B2AE3D27D4EB4FL)) {
                                    mantle.set(worldX, zone.floor, worldZ, MarkerMatter.CAVE_FLOOR);
                                }
                                IrisBiome floorBiome = caveBiomes.boundaryBiome(terrain, localX, floor, localZ, worldX, worldZ);
                                IrisBiome ceilingBiome = caveBiomes.boundaryBiome(terrain, localX, y - 1, localZ, worldX, worldZ);
                                decorateZone(decorationColumn.moveTo(localX, localZ, worldX, worldZ), zone,
                                        floorBiome, ceilingBiome, floorCell);
                                decorated = true;
                                if (extent != null) {
                                    top = extent.highestStoredY(localX, localZ);
                                }
                                column.begin(localX, localZ, top);
                            }
                            floor = -1;
                        }
                    } else if (floor < 0 && (previousKnown ? previousSolid
                            : solids.test(column.get(y - 1)))) {
                        floor = y;
                    }
                    previousSolid = solid;
                    previousKnown = !decorated;
                }
            }
        }
        CaveTerrainSnapshot cells = terrain;
        restoreSubterrainSolids(output, blockX >> 4, blockZ >> 4, true, (worldX, y, worldZ) -> cells.hydrology(worldX & 15, y, worldZ & 15));
    }

    /** The cave biomes a content pass paints its decorations with, remembered for that pass only. */
    CaveBiomeLookup caveBiomesFor(CaveInputs inputs) {
        return new CaveBiomeLookup(inputs, caveBlendSeed, new Long2ObjectOpenHashMap<>(256), new HashMap<>());
    }

    private void decorateZone(DecorationColumn column, CaveZone zone, IrisBiome floorBiome, IrisBiome ceilingBiome,
                              SubterrainCell feature) {
        boolean reservedPassage = feature.owned() && feature.room().reservedPassage();
        Hunk<NativeBlockState> output = column.output();
        int localX = column.localX();
        int localZ = column.localZ();
        int maxY = output.getHeight();
        IrisDecorator[] surfaceDecorators = floorBiome == null
                ? new IrisDecorator[0]
                : floorBiome.getDecoratorBucket(IrisDecorationPart.NONE);
        if (!reservedPassage && surfaceDecorators.length > 0 && hasStableCaveFloorSupport(output, localX, zone.getFloor(), localZ)) {
            decorant.getSurfaceDecorator().decorate(column, floorBiome, InferredType.CAVE, zone.getFloor() - 1, zone.airThickness());
        }

        IrisDecorator[] ceilingDecorators = ceilingBiome == null
                ? new IrisDecorator[0]
                : ceilingBiome.getDecoratorBucket(IrisDecorationPart.CEILING);
        int ceilingSpace = zone.airThickness() - (reservedPassage ? 3 : 0);
        if (ceilingSpace > 0 && ceilingDecorators.length > 0 && zone.getCeiling() + 1 < maxY && BlockStates.isSolid(output.getRaw(localX, zone.getCeiling() + 1, localZ))) {
            decorant.getCeilingDecorator().decorate(column, ceilingBiome, InferredType.CAVE, zone.getCeiling(), ceilingSpace);
        }

    }

    private boolean isNaturalTerrainOpening(IrisComplex complex, int x, int y, int z, ChunkContext context) {
        ChunkContext.TransitionTerrainColumn transition = context == null ? null
                : context.getTransitionTerrain(x & 15, z & 15);
        if (transition == null) {
            return CaveBiomeLookup.isNaturalTerrainOpening(getEngine(), complex, x, y, z);
        }
        Terrain3DColumn natural = CaveBiomeLookup.naturalOpeningColumn(complex, x, z);
        return natural != null && IrisDecorantActuator.isTransitionTerrainOpening(natural, transition, y)
                && !getEngine().isAdditionalTerrainOwned(x, y, z);
    }

    static boolean hasStableCaveFloorSupport(Hunk<NativeBlockState> output, int x, int floorY, int z) {
        if (floorY <= 0) {
            return false;
        }
        NativeBlockState support = output.getRaw(x, floorY - 1, z);
        if (!BlockStates.isSolid(support)) {
            return false;
        }
        return !isGravityAffected(support) || floorY > 1 && BlockStates.isSolid(output.getRaw(x, floorY - 2, z));
    }

    static boolean isGravityAffected(NativeBlockState state) {
        return IrisProceduralBlocks.isGravityAffected(state);
    }

    private static final class ColumnWindow {
        private static final int ROWS = 16;

        private final Hunk<NativeBlockState> output;
        private final NativeBlockState[] states;
        private int x;
        private int z;
        private int limit;
        private int from;
        private int to;

        private ColumnWindow(Hunk<NativeBlockState> output, int height) {
            this.output = output;
            this.states = new NativeBlockState[height];
        }

        private void begin(int localX, int localZ, int top) {
            x = localX;
            z = localZ;
            limit = Math.min(top, states.length - 1);
            from = 0;
            to = -1;
        }

        private NativeBlockState get(int y) {
            if (y < from || y > to) {
                if (y > limit) {
                    return output.getRaw(x, y, z);
                }
                from = y;
                to = Math.min(limit, y + ROWS - 1);
                ColumnReadHunk.readColumn(output, x, z, from, to, states, from);
            }
            return states[y];
        }
    }

    private static final class SolidMemo {
        private NativeBlockState state;
        private boolean solid;

        private boolean test(NativeBlockState candidate) {
            if (candidate != state) {
                state = candidate;
                solid = BlockStates.isSolid(candidate);
            }
            return solid;
        }
    }

    @Data
    public static class CaveZone {
        private int ceiling = -1;
        private int floor = -1;

        public int airThickness() {
            return (ceiling - floor) - 1;
        }

        public boolean isValid(int height) {
            return floor < ceiling && ceiling - floor >= 1 && floor >= 0 && ceiling <= height && airThickness() > 0;
        }

        public String toString() {
            return floor + "-" + ceiling;
        }
    }

    @FunctionalInterface
    interface HydrologyCells {
        HydrologyCaveCell at(int worldX, int y, int worldZ);
    }
}
