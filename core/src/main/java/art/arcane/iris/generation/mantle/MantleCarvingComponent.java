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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.iris.generation.stream.BakedDoubleStream;
import art.arcane.iris.generation.stream.BakedStream;
import art.arcane.iris.generation.stream.ChunkFillableDoubleStream2D;
import art.arcane.iris.generation.simd.SimdSupport;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;

import java.util.TreeSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@ComponentFlag(ReservedFlag.CARVED)
public class MantleCarvingComponent extends IrisMantleComponent {
    private static final int CHUNK_SIZE = 16;
    private static final int CHUNK_AREA = CHUNK_SIZE * CHUNK_SIZE;
    private static final int BLEND_RADIUS = 3;
    private static final int FIELD_SIZE = CHUNK_SIZE + (BLEND_RADIUS * 2);
    private static final double MIN_WEIGHT = 0.08D;
    private static final double THRESHOLD_PENALTY = 0.24D;
    private static final int MAX_POOLED_WEIGHT_BUFFERS = 64;
    private static final int KERNEL_WIDTH = (BLEND_RADIUS * 2) + 1;
    private static final int KERNEL_SIZE = KERNEL_WIDTH * KERNEL_WIDTH;
    private static final int[] KERNEL_DX = new int[KERNEL_SIZE];
    private static final int[] KERNEL_DZ = new int[KERNEL_SIZE];
    private static final double[] KERNEL_WEIGHT = new double[KERNEL_SIZE];
    private static final int NEIGHBOURS = 9;
    private static final int[] NEIGHBOUR_DX = new int[NEIGHBOURS];
    private static final int[] NEIGHBOUR_DZ = new int[NEIGHBOURS];
    private static final long[][] NEIGHBOUR_COLUMNS = new long[NEIGHBOURS][4];
    private static final int[] FIELD_NEIGHBOUR = new int[FIELD_SIZE * FIELD_SIZE];
    private static final int[] FIELD_COLUMN = new int[FIELD_SIZE * FIELD_SIZE];
    private static final ScratchPool<BlendScratch> BLEND_SCRATCH = new ScratchPool<>(BlendScratch::new);

    private final Object profileCarverLock = new Object();
    private CaveDensityGrid densityGrid;
    private volatile NamedCaveCarving namedCaves;
    private volatile Map<IrisCaveProfile, IrisCaveCarver3D> profileCarvers = new IdentityHashMap<>();

    static {
        int kernelIndex = 0;
        for (int offsetX = -BLEND_RADIUS; offsetX <= BLEND_RADIUS; offsetX++) {
            for (int offsetZ = -BLEND_RADIUS; offsetZ <= BLEND_RADIUS; offsetZ++) {
                KERNEL_DX[kernelIndex] = offsetX;
                KERNEL_DZ[kernelIndex] = offsetZ;
                int edgeDistance = Math.max(Math.abs(offsetX), Math.abs(offsetZ));
                KERNEL_WEIGHT[kernelIndex] = (BLEND_RADIUS + 1D) - edgeDistance;
                kernelIndex++;
            }
        }
        for (int neighbour = 0; neighbour < NEIGHBOURS; neighbour++) {
            NEIGHBOUR_DX[neighbour] = (neighbour / 3) - 1;
            NEIGHBOUR_DZ[neighbour] = (neighbour % 3) - 1;
        }
        for (int fieldX = 0; fieldX < FIELD_SIZE; fieldX++) {
            int offsetX = fieldX - BLEND_RADIUS;
            for (int fieldZ = 0; fieldZ < FIELD_SIZE; fieldZ++) {
                int offsetZ = fieldZ - BLEND_RADIUS;
                int neighbour = ((Math.floorDiv(offsetX, CHUNK_SIZE) + 1) * 3) + Math.floorDiv(offsetZ, CHUNK_SIZE) + 1;
                int column = ((offsetZ & (CHUNK_SIZE - 1)) << 4) | (offsetX & (CHUNK_SIZE - 1));
                int fieldIndex = (fieldX * FIELD_SIZE) + fieldZ;
                FIELD_NEIGHBOUR[fieldIndex] = neighbour;
                FIELD_COLUMN[fieldIndex] = column;
                NEIGHBOUR_COLUMNS[neighbour][column >>> 6] |= 1L << (column & 63);
            }
        }
    }

    private final boolean recordMetrics;
    private final CaveProbe probe;

    public MantleCarvingComponent(EngineMantle engineMantle) {
        this(engineMantle, true);
    }

    MantleCarvingComponent(EngineMantle engineMantle, boolean recordMetrics) {
        this(engineMantle, recordMetrics, null);
    }

    MantleCarvingComponent(EngineMantle engineMantle, boolean recordMetrics, CaveProbe probe) {
        super(engineMantle, ReservedFlag.CARVED, 0);
        this.probe = probe;
        this.recordMetrics = recordMetrics;
    }

    @Override
    public MatterGenerationPhase getGenerationPhase() {
        return MatterGenerationPhase.TERRAIN;
    }

    @Override
    public void hotload() {
        super.hotload();
        // Hotload swaps in fresh IrisCaveProfile instances (identity keys), so retained
        // entries would strand a full carver set pinning the closed IrisData per reload.
        // Carvers rebuild deterministically from the carve seed, so output is unchanged.
        synchronized (profileCarverLock) {
            namedCaves = null;
            profileCarvers = new IdentityHashMap<>();
            if (densityGrid != null) {
                densityGrid.clear();
            }
        }
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.CAVES;
    }

    @Override
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        carve(writer, x, z, context, HeightBand.UNLIMITED);
    }

    /** Carves only the heights of the band, exactly as the whole chunk has them. */
    void carve(MantleWriter writer, int x, int z, ChunkContext context, HeightBand band) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsMantleChunkWrite(x, z)) {
            return;
        }
        double[] landRoom = CaveLandRoom.of(complex.getLand(), x, z);
        if (landRoom != null && Arrays.stream(landRoom).allMatch(room -> room == 0D)) {
            return;
        }
        BlendScratch scratch = BLEND_SCRATCH.borrow();
        try {
            scratch.landRoom = landRoom;
            carve(writer, x, z, context, band, scratch);
        } finally {
            scratch.release();
            BLEND_SCRATCH.release(scratch);
        }
    }

    private void carve(MantleWriter writer, int x, int z, ChunkContext context, HeightBand band, BlendScratch blendScratch) {
        IrisComplex complex = context.getComplex();
        IrisDimensionCarvingResolver.State resolverState = IrisDimensionCarvingResolver.threadState(getEngineMantle().getEngine());
        int[] chunkSurfaceHeights = prepareChunkSurfaceHeights(x, z, context, blendScratch.chunkSurfaceHeights,
                blendScratch.chunkSurfaceHeightSamples);
        PrecisionStopwatch resolveStopwatch = PrecisionStopwatch.start();
        List<WeightedProfile> weightedProfiles = resolveWeightedProfiles(x, z, complex, resolverState, blendScratch);
        if (recordMetrics) getEngineMantle().getEngine().getMetrics().getCarveResolve().put(resolveStopwatch.getMilliseconds());
        long[] surfaceFluidBoundaries = blendScratch.surfaceFluidBoundaries;
        SurfaceFluidBoundaryPlan.fill(
                chunkSurfaceHeights,
                blendScratch.fieldSurfaceHeights,
                blendScratch.fieldHasFluid,
                blendScratch.fieldFluidHeights,
                FIELD_SIZE,
                BLEND_RADIUS,
                surfaceFluidBoundaries
        );
        int[] caveCeilings = CaveCeilingMask.fill(x, z, complex.getHydrologyRuntime()::raster,
                blendScratch.caveCeilingField, blendScratch.caveCeilings) ? blendScratch.caveCeilings : null;
        int[] valleyCeilings = CaveCeilingMask.valleyCeilings(x, z, complex.getHydrologyRuntime()::raster);
        WaterCaveCorridor corridor = WaterCaveCorridor.of(complex.getHydrologyRuntime().waterCaves(x, z, WaterCaveCorridor.REACH), x, z);
        // Density profiles and orphan removal run on the caller while the GPU fills
        // the actual cave bands. Only the shape calculations can run out of order.
        UpperDimensionContext upperCtx = getEngineMantle().getEngine().getUpperContext();
        boolean ahead = !weightedProfiles.isEmpty() && GridCompute.hasTunnels();
        Consumer<CaveCellSink> prepared = ahead ? namedPass(x, z, blendScratch, caveCeilings, valleyCeilings,
                resolverState, upperCtx, corridor, band, true) : null;
        CaveFluidSupportPlan fluidSupportPlan = new CaveFluidSupportPlan();
        int[] bandCaps = null;
        for (WeightedProfile weightedProfile : weightedProfiles) {
            int[] caps = caveCeilings;
            if (weightedProfile.roof != null) {
                if (caveCeilings == null) {
                    caps = weightedProfile.roof;
                } else {
                    if (bandCaps == null) {
                        bandCaps = new int[CHUNK_AREA];
                        for (int c = 0; c < CHUNK_AREA; c++) bandCaps[c] = Math.min(caveCeilings[c], weightedProfile.roof[c]);
                    }
                    caps = bandCaps;
                }
            }
            carveProfile(weightedProfile, writer, x, z, chunkSurfaceHeights, surfaceFluidBoundaries, caps, valleyCeilings,
                    fluidSupportPlan, corridor, band);
        }

        if (upperCtx != null && getDimension().isUpperDimensionCarving()) {
            carveUpperTerrain(upperCtx, weightedProfiles, writer, x, z, fluidSupportPlan, corridor, band);
        }
        MantleChunk<Matter> carved = writer.acquireChunk(x, z);
        if (carved != null) fluidSupportPlan.resolve(new MantleCaveCellSink(carved, getEngineMantle().getEngine().getHeight()));

        if (!weightedProfiles.isEmpty()) {
            CarveOrphanSweep.sweepChunk(
                    writer.acquireChunk(x, z),
                    chunkSurfaceHeights,
                    maxSurfaceBreakDepth(weightedProfiles),
                    writer.getMantle().getWorldHeight() - 1,
                    surfaceFluidBoundaries,
                    CaveCeilingMask.lowest(caveCeilings, valleyCeilings),
                    corridor
            );
        }
        if (!ahead) {
            prepared = namedPass(x, z, blendScratch, caveCeilings, valleyCeilings, resolverState, upperCtx, corridor, band, false);
        }
        if (prepared != null) {
            CaveCellBuffer cells = new CaveCellBuffer(writer.acquireChunk(x, z), getEngineMantle().getEngine().getHeight());
            prepared.accept(cells);
            cells.flush();
        }
        rasterizeSubterrain(writer, x, z, complex, caveCeilings);
    }

    private Consumer<CaveCellSink> namedPass(int cx, int cz, BlendScratch scratch, int[] caps, int[] valleyCeilings,
                            IrisDimensionCarvingResolver.State state, UpperDimensionContext upper, WaterCaveCorridor corridor,
                            HeightBand band, boolean ahead) {
        Engine engine = getEngineMantle().getEngine();
        var loader = engine.getData() == null ? null : engine.getData().getCaveLoader();
        if (loader == null || loader.getPossibleKeys().length == 0) return null;
        NamedCaveCarving carving = namedCaves;
        if (carving == null) {
            synchronized (profileCarverLock) {
                if (namedCaves == null) namedCaves = new NamedCaveCarving(engine, probe);
                carving = namedCaves;
            }
        }
        int x = cx << 4, z = cz << 4;
        int[] ceiling = null;
        if (upper != null && getDimension().isUpperDimensionCarving()) {
            ceiling = new int[CHUNK_AREA];
            for (int i = 0; i < CHUNK_AREA; i++) ceiling[i] = upper.getEffectiveSurfaceY(x + (i >> 4), z + (i & 15));
        }
        var terrain = new NamedCaveCarving.Terrain(scratch.chunkSurfaceHeights, scratch.surfaceFluidBoundaries, caps,
                valleyCeilings, ceiling, BLEND_RADIUS, scratch.fieldRegions, scratch.fieldSurfaceBiomes, scratch.fieldCaveBiomes, corridor,
                scratch.landRoom);
        NamedCaveCarving selected = carving;
        if (ahead) return selected.prepare(x, z, terrain, state, band);
        return cells -> selected.carve(x, z, terrain, cells, state, band);
    }

    private void rasterizeSubterrain(MantleWriter writer, int chunkX, int chunkZ, IrisComplex complex, int[] caveCeilings) {
        SubterrainPlanner planner = complex.getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return;
        }
        int minimumY = getEngineMantle().getEngine().getWorld().minHeight();
        SubterrainRasterizer.rasterize(planner, chunkX, chunkZ, (x, worldY, z, cell) -> {
            int y = worldY - minimumY;
            if (y <= 0 || y >= writer.getMantle().getWorldHeight()) {
                return;
            }
            if (cell.solid() && !cell.room().reservedSolid()) {
                return;
            }
            if (!cell.solid() && caveCeilings != null && y > caveCeilings[PowerOfTwoCoordinates.packLocal16(x & 15, z & 15)]) {
                return;
            }
            if (cell.solid()) {
                writer.clearData(x, y, z, MatterCavern.class);
            } else {
                writer.setData(x, y, z, SubterrainRasterizer.cavern(cell));
            }
            if (cell.solid()) {
                writer.setData(x, y, z, planner.state(cell));
            } else {
                writer.clearData(x, y, z, NativeBlockState.class);
            }
        });
    }

    private static int maxSurfaceBreakDepth(List<WeightedProfile> weightedProfiles) {
        int maxDepth = 0;
        for (WeightedProfile weightedProfile : weightedProfiles) {
            maxDepth = Math.max(maxDepth, Math.max(0, weightedProfile.profile.getSurfaceBreakDepth()));
        }
        return maxDepth;
    }

    @ChunkCoordinates
    private void carveProfile(WeightedProfile weightedProfile, MantleWriter writer, int cx, int cz,
                              int[] chunkSurfaceHeights, long[] surfaceFluidBoundaries, int[] caveCeilings, int[] valleyCeilings,
                              CaveFluidSupportPlan fluidSupportPlan, WaterCaveCorridor corridor, HeightBand band) {
        IrisCaveCarver3D carver = getCarver(weightedProfile.profile);
        carver.carve(writer, cx, cz, weightedProfile.columnWeights, MIN_WEIGHT, THRESHOLD_PENALTY,
                weightedProfile.worldYRange, chunkSurfaceHeights, surfaceFluidBoundaries, caveCeilings, valleyCeilings, null,
                fluidSupportPlan, corridor, band);
    }

    private void carveUpperTerrain(UpperDimensionContext upperCtx, List<WeightedProfile> normalProfiles,
                                   MantleWriter writer, int cx, int cz,
                                   CaveFluidSupportPlan fluidSupportPlan, WaterCaveCorridor corridor, HeightBand band) {
        int chunkHeight = getEngineMantle().getEngine().getHeight();
        int worldMinHeight = getEngineMantle().getEngine().getWorld().minHeight();
        int baseX = PowerOfTwoCoordinates.chunkToBlock(cx);
        int baseZ = PowerOfTwoCoordinates.chunkToBlock(cz);

        int minUpperSurfaceY = chunkHeight;
        for (int localX = 0; localX < CHUNK_SIZE; localX++) {
            int worldX = baseX + localX;
            for (int localZ = 0; localZ < CHUNK_SIZE; localZ++) {
                int worldZ = baseZ + localZ;
                int upperY = upperCtx.getEffectiveSurfaceY(worldX, worldZ);
                if (upperY < minUpperSurfaceY) {
                    minUpperSurfaceY = upperY;
                }
            }
        }

        if (minUpperSurfaceY >= chunkHeight - 2) {
            return;
        }

        IrisRange upperYRange = new IrisRange(
                minUpperSurfaceY + worldMinHeight,
                chunkHeight - 1 + worldMinHeight
        );
        IrisRange fullVerticalRange = new IrisRange(0, chunkHeight);

        int[] ceilingSurfaceHeights = new int[CHUNK_AREA];
        Arrays.fill(ceilingSurfaceHeights, chunkHeight - 1);

        for (WeightedProfile weightedProfile : normalProfiles) {
            IrisRange constrainedRange;
            if (weightedProfile.worldYRange != null) {
                double min = Math.max(weightedProfile.worldYRange.getMin(), upperYRange.getMin());
                double max = Math.min(weightedProfile.worldYRange.getMax(), upperYRange.getMax());
                if (min >= max) {
                    continue;
                }
                constrainedRange = new IrisRange(min, max);
            } else {
                constrainedRange = upperYRange;
            }
            IrisCaveCarver3D carver = getCarver(weightedProfile.profile);
            carver.carve(writer, cx, cz, weightedProfile.columnWeights, MIN_WEIGHT, THRESHOLD_PENALTY,
                    constrainedRange, ceilingSurfaceHeights, null, weightedProfile.roof, null, fullVerticalRange, fluidSupportPlan, corridor,
                    band);
        }
    }

    private List<WeightedProfile> resolveWeightedProfiles(int chunkX, int chunkZ, IrisComplex complex,
                                                          IrisDimensionCarvingResolver.State resolverState,
                                                          BlendScratch blendScratch) {
        blendScratch.nextWeightBuffer = 0;
        fillProfileField(blendScratch.profileField, chunkX, chunkZ, complex, resolverState, blendScratch);
        List<WeightedProfile> ordinary = blendProfiles(blendScratch, null, null);
        ordinary.sort(MantleCarvingComponent::compareByCarveOrder);
        List<WeightedProfile> resolvedProfiles = resolveDimensionCarvingProfiles(chunkX, chunkZ, resolverState, blendScratch);
        resolvedProfiles.addAll(ordinary);
        return resolvedProfiles;
    }

    // Blend each band independently. A single hard child choice for an entire column
    // cuts a vertical face through every chamber intersecting the biome boundary.
    private List<WeightedProfile> blendProfiles(BlendScratch blendScratch, IrisRange band, int[] roof) {
        IrisCaveProfile[] profileField = blendScratch.profileField;
        Map<IrisCaveProfile, double[]> columnProfileWeights = blendScratch.columnProfileWeights;
        List<IrisCaveProfile> profileOrder = blendScratch.profileOrder;
        IrisCaveProfile[] kernelProfiles = blendScratch.kernelProfiles;
        double[] kernelProfileWeights = blendScratch.kernelProfileWeights;
        // One profile all over weighs 1 in every column, whether its neighbours are counted or not.
        boolean blend = (band == null || getDimension().isVaryCaveWalls()) && !isOneProfile(profileField);
        columnProfileWeights.clear();
        profileOrder.clear();

        for (int localX = 0; localX < CHUNK_SIZE; localX++) {
            for (int localZ = 0; localZ < CHUNK_SIZE; localZ++) {
                int profileCount = 0;
                int centerX = localX + BLEND_RADIUS;
                int centerZ = localZ + BLEND_RADIUS;
                // A disabled band must stay sealed even if its neighbours have profiles.
                if (band != null && !isProfileEnabled(profileField[centerX * FIELD_SIZE + centerZ])) continue;
                double totalKernelWeight = 0D;

                // Without blending the center alone owns this column, as in existing packs.
                int start = blend ? 0 : KERNEL_SIZE / 2;
                int end = blend ? KERNEL_SIZE : start + 1;
                for (int kernelIndex = start; kernelIndex < end; kernelIndex++) {
                    int sampleX = centerX + KERNEL_DX[kernelIndex];
                    int sampleZ = centerZ + KERNEL_DZ[kernelIndex];
                    IrisCaveProfile profile = profileField[(sampleX * FIELD_SIZE) + sampleZ];
                    if (!isProfileEnabled(profile)) {
                        continue;
                    }

                    double kernelWeight = KERNEL_WEIGHT[kernelIndex];
                    int existingIndex = findProfileIndex(kernelProfiles, profileCount, profile);
                    if (existingIndex >= 0) {
                        kernelProfileWeights[existingIndex] += kernelWeight;
                    } else {
                        kernelProfiles[profileCount] = profile;
                        kernelProfileWeights[profileCount] = kernelWeight;
                        profileCount++;
                    }
                    totalKernelWeight += kernelWeight;
                }

                if (totalKernelWeight <= 0D || profileCount == 0) {
                    continue;
                }

                int columnIndex = PowerOfTwoCoordinates.packLocal16(localX, localZ);
                double landRoom = blendScratch.landRoom == null ? 1D : blendScratch.landRoom[columnIndex];
                for (int profileIndex = 0; profileIndex < profileCount; profileIndex++) {
                    IrisCaveProfile profile = kernelProfiles[profileIndex];
                    double kernelWeight = kernelProfileWeights[profileIndex];
                    kernelProfiles[profileIndex] = null;
                    kernelProfileWeights[profileIndex] = 0D;

                    double columnWeight = clampWeight(kernelWeight / totalKernelWeight) * landRoom;
                    if (columnWeight < MIN_WEIGHT) {
                        continue;
                    }

                    double[] weights = columnProfileWeights.get(profile);
                    if (weights == null) {
                        weights = blendScratch.acquireWeights();
                        columnProfileWeights.put(profile, weights);
                        profileOrder.add(profile);
                    }
                    weights[columnIndex] = columnWeight;
                }
            }
        }

        List<WeightedProfile> columnWeightedProfiles = new ArrayList<>();
        for (IrisCaveProfile profile : profileOrder) {
            double[] weights = columnProfileWeights.get(profile);
            if (weights == null) {
                continue;
            }

            // averageWeight ranks and orders carve passes, so it must be bit-identical across
            // installations: kernels.sum reassociates FP addition under the vector kernel,
            // making profile order depend on a JVM flag. max() is order-independent and safe.
            double maxWeight = SimdSupport.kernels().max(weights, weights.length);

            if (maxWeight < MIN_WEIGHT) {
                continue;
            }

            double averageWeight = computeAverageWeight(weights);
            columnWeightedProfiles.add(new WeightedProfile(profile, weights, averageWeight, band, columnWeightedProfiles.size(), roof));
        }

        return columnWeightedProfiles;
    }

    private List<WeightedProfile> resolveDimensionCarvingProfiles(int chunkX, int chunkZ, IrisDimensionCarvingResolver.State resolverState, BlendScratch blendScratch) {
        List<WeightedProfile> weightedProfiles = new ArrayList<>();
        List<IrisDimensionCarvingEntry> entries = getDimension().getCarving();
        if (entries == null || entries.isEmpty()) {
            return weightedProfiles;
        }

        Engine engine = getEngineMantle().getEngine();
        int baseX = PowerOfTwoCoordinates.chunkToBlock(chunkX);
        int baseZ = PowerOfTwoCoordinates.chunkToBlock(chunkZ);

        TreeSet<Integer> boundaries = new TreeSet<>();
        int minimumY = engine.getWorld().minHeight();
        int maximumY = engine.getWorld().maxHeight();
        boundaries.add(minimumY);
        boundaries.add(maximumY);
        for (IrisDimensionCarvingEntry candidate : entries) {
            if (candidate != null && candidate.getWorldYRange() != null) {
                boundaries.add(Math.max(minimumY, Math.min(maximumY, (int) Math.ceil(candidate.getWorldYRange().getMin()))));
                boundaries.add(Math.max(minimumY, Math.min(maximumY, (int) Math.floor(candidate.getWorldYRange().getMax()) + 1)));
            }
        }
        Integer previous = null;
        for (int boundary : boundaries) {
            // A child entry can share its parent's band. Only the selected root may
            // contribute noise, just as for the biome and the named shape in this column.
            var entry = previous == null ? null : IrisDimensionCarvingResolver.resolveRootEntry(engine, previous, resolverState);
            if (entry != null) {
                for (int i = 0; i < blendScratch.profileField.length; i++) {
                    int x = baseX + i / FIELD_SIZE - BLEND_RADIUS;
                    int z = baseZ + i % FIELD_SIZE - BLEND_RADIUS;
                    var child = IrisDimensionCarvingResolver.resolveFromRoot(engine, entry, x, previous, z, resolverState);
                    IrisBiome biome = IrisDimensionCarvingResolver.resolveEntryBiome(engine, child, resolverState);
                    blendScratch.profileField[i] = biome == null ? null : biome.getCaveProfile();
                }
                var edge = resolverState.ceiling(engine);
                boolean rolling = edge != null && edge.level() == boundary - 1;
                int[] roof = rolling ? edge.limits(baseX, baseZ, minimumY, true) : null;
                IrisRange worldYRange = new IrisRange(previous, boundary - 1 + (rolling ? edge.variation() : 0));
                weightedProfiles.addAll(blendProfiles(blendScratch, worldYRange, roof));
            }
            previous = boundary;
        }

        return weightedProfiles;
    }

    private void fillProfileField(IrisCaveProfile[] profileField, int chunkX, int chunkZ, IrisComplex complex, IrisDimensionCarvingResolver.State resolverState, BlendScratch blendScratch) {
        int startX = PowerOfTwoCoordinates.chunkToBlock(chunkX) - BLEND_RADIUS;
        int startZ = PowerOfTwoCoordinates.chunkToBlock(chunkZ) - BLEND_RADIUS;
        prefillProfileFieldSamples(chunkX, chunkZ, startX, startZ, complex, blendScratch);

        for (int fieldX = 0; fieldX < FIELD_SIZE; fieldX++) {
            int worldX = startX + fieldX;
            for (int fieldZ = 0; fieldZ < FIELD_SIZE; fieldZ++) {
                int worldZ = startZ + fieldZ;
                int fieldIndex = (fieldX * FIELD_SIZE) + fieldZ;
                profileField[fieldIndex] = resolveColumnProfile(
                        worldX,
                        worldZ,
                        blendScratch.fieldSurfaceHeights[fieldIndex],
                        blendScratch.fieldRegions[fieldIndex],
                        blendScratch.fieldSurfaceBiomes[fieldIndex],
                        blendScratch.fieldCaveBiomes[fieldIndex],
                        resolverState
                );
            }
        }
    }

    private static boolean isOneProfile(IrisCaveProfile[] profiles) {
        for (IrisCaveProfile profile : profiles) {
            if (profile != profiles[0]) {
                return false;
            }
        }
        return true;
    }

    private int findProfileIndex(IrisCaveProfile[] profiles, int size, IrisCaveProfile profile) {
        for (int index = 0; index < size; index++) {
            if (profiles[index] == profile) {
                return index;
            }
        }

        return -1;
    }

    private IrisCaveProfile resolveColumnProfile(
            int worldX,
            int worldZ,
            double surfaceHeight,
            IrisRegion region,
            IrisBiome surfaceBiome,
            IrisBiome caveBiome,
            IrisDimensionCarvingResolver.State resolverState
    ) {
        IrisCaveProfile resolved = null;
        IrisCaveProfile dimensionProfile = getDimension().getCaveProfile();
        if (isProfileEnabled(dimensionProfile)) {
            resolved = dimensionProfile;
        }

        if (region != null) {
            IrisCaveProfile regionProfile = region.getCaveProfile();
            if (isProfileEnabled(regionProfile)) {
                resolved = regionProfile;
            }
        }

        if (surfaceBiome != null) {
            IrisCaveProfile surfaceProfile = surfaceBiome.getCaveProfile();
            if (isProfileEnabled(surfaceProfile)) {
                resolved = surfaceProfile;
            }
        }

        int roundedSurfaceY = (int) Math.round(surfaceHeight);
        int sampleY = Math.max(1, roundedSurfaceY - 56);
        int worldY = sampleY + getEngineMantle().getEngine().getWorld().minHeight();
        IrisBiome resolvedCarvingBiome = IrisDimensionCarvingResolver.resolveBiome(
                getEngineMantle().getEngine(), worldX, worldY, worldZ, resolverState);
        if (resolvedCarvingBiome != null) caveBiome = resolvedCarvingBiome;
        if (caveBiome != null) {
            IrisBiome effectiveCaveBiome = caveBiome;
            if (resolvedCarvingBiome == null && surfaceBiome != null) {
                if (surfaceBiome != null) {
                    int truncatedSurfaceY = (int) surfaceHeight;
                    int depthBelowSurface = truncatedSurfaceY - sampleY;
                    if (depthBelowSurface <= 0) {
                        effectiveCaveBiome = surfaceBiome;
                    } else {
                        int minDepth = Math.max(0, caveBiome.getCaveMinDepthBelowSurface());
                        if (depthBelowSurface < minDepth) {
                            effectiveCaveBiome = surfaceBiome;
                        }
                    }
                }
            }

            IrisCaveProfile caveProfile = effectiveCaveBiome.getCaveProfile();
            if (isProfileEnabled(caveProfile)) {
                resolved = caveProfile;
            }
        }

        return resolved;
    }

    private void prefillProfileFieldSamples(int chunkX, int chunkZ, int startX, int startZ, IrisComplex complex, BlendScratch blendScratch) {
        fillFieldHeights(complex.getNaturalHeightStream(), chunkX, chunkZ, startX, startZ, blendScratch);
        double fluidHeight = complex.getFluidHeight();
        Arrays.fill(blendScratch.fieldFluidHeights, fluidHeight);
        fillFieldFluidPresence(complex.getFluidStream(), chunkX, chunkZ, startX, startZ, Math.round(fluidHeight), blendScratch);
        fillFieldObjects(complex.getRegionStream(), chunkX, chunkZ, startX, startZ, blendScratch.fieldRegions, blendScratch.neighbourObjects);
        fillFieldObjects(complex.getNaturalTrueBiomeStream(), chunkX, chunkZ, startX, startZ, blendScratch.fieldSurfaceBiomes, blendScratch.neighbourObjects);
        fillFieldObjects(complex.getCaveBiomeStream(), chunkX, chunkZ, startX, startZ, blendScratch.fieldCaveBiomes, blendScratch.neighbourObjects);
    }

    @SuppressWarnings("unchecked")
    private <T> void fillFieldObjects(ProceduralStream<T> stream, int chunkX, int chunkZ, int startX, int startZ, T[] target, Object[][] neighbourObjects) {
        if (stream instanceof BakedStream<?> baked) {
            for (int neighbour = 0; neighbour < NEIGHBOURS; neighbour++) {
                baked.fillColumns(chunkX + NEIGHBOUR_DX[neighbour], chunkZ + NEIGHBOUR_DZ[neighbour],
                        NEIGHBOUR_COLUMNS[neighbour], neighbourObjects[neighbour]);
            }
            for (int fieldIndex = 0; fieldIndex < target.length; fieldIndex++) {
                target[fieldIndex] = (T) neighbourObjects[FIELD_NEIGHBOUR[fieldIndex]][FIELD_COLUMN[fieldIndex]];
            }
            return;
        }
        for (int fieldX = 0; fieldX < FIELD_SIZE; fieldX++) {
            int worldX = startX + fieldX;
            for (int fieldZ = 0; fieldZ < FIELD_SIZE; fieldZ++) {
                target[(fieldX * FIELD_SIZE) + fieldZ] = stream.get(worldX, startZ + fieldZ);
            }
        }
    }

    private void fillFieldHeights(ProceduralStream<Double> stream, int chunkX, int chunkZ, int startX, int startZ, BlendScratch blendScratch) {
        double[] target = blendScratch.fieldSurfaceHeights;
        if (stream instanceof BakedDoubleStream baked) {
            double[][] neighbourHeights = blendScratch.neighbourHeights;
            for (int neighbour = 0; neighbour < NEIGHBOURS; neighbour++) {
                baked.fillColumns(chunkX + NEIGHBOUR_DX[neighbour], chunkZ + NEIGHBOUR_DZ[neighbour],
                        NEIGHBOUR_COLUMNS[neighbour], neighbourHeights[neighbour]);
            }
            for (int fieldIndex = 0; fieldIndex < target.length; fieldIndex++) {
                target[fieldIndex] = neighbourHeights[FIELD_NEIGHBOUR[fieldIndex]][FIELD_COLUMN[fieldIndex]];
            }
            return;
        }
        for (int fieldX = 0; fieldX < FIELD_SIZE; fieldX++) {
            int worldX = startX + fieldX;
            for (int fieldZ = 0; fieldZ < FIELD_SIZE; fieldZ++) {
                target[(fieldX * FIELD_SIZE) + fieldZ] = stream.getDouble(worldX, startZ + fieldZ);
            }
        }
    }

    private void fillFieldFluidPresence(ProceduralStream<NativeBlockState> stream, int chunkX, int chunkZ, int startX, int startZ,
                                        long roundedFluidHeight, BlendScratch blendScratch) {
        double[] surfaceHeights = blendScratch.fieldSurfaceHeights;
        boolean[] target = blendScratch.fieldHasFluid;
        if (stream instanceof BakedStream<?> baked) {
            long[][] submerged = blendScratch.neighbourSubmerged;
            for (long[] columns : submerged) {
                Arrays.fill(columns, 0L);
            }
            for (int fieldIndex = 0; fieldIndex < target.length; fieldIndex++) {
                if (Math.round(surfaceHeights[fieldIndex]) < roundedFluidHeight) {
                    int column = FIELD_COLUMN[fieldIndex];
                    submerged[FIELD_NEIGHBOUR[fieldIndex]][column >>> 6] |= 1L << (column & 63);
                }
            }
            Object[][] neighbourObjects = blendScratch.neighbourObjects;
            for (int neighbour = 0; neighbour < NEIGHBOURS; neighbour++) {
                long[] columns = submerged[neighbour];
                if ((columns[0] | columns[1] | columns[2] | columns[3]) != 0L) {
                    baked.fillColumns(chunkX + NEIGHBOUR_DX[neighbour], chunkZ + NEIGHBOUR_DZ[neighbour],
                            columns, neighbourObjects[neighbour]);
                }
            }
            for (int fieldIndex = 0; fieldIndex < target.length; fieldIndex++) {
                target[fieldIndex] = Math.round(surfaceHeights[fieldIndex]) < roundedFluidHeight
                        && B.isFluid((NativeBlockState) neighbourObjects[FIELD_NEIGHBOUR[fieldIndex]][FIELD_COLUMN[fieldIndex]]);
            }
            return;
        }
        for (int fieldX = 0; fieldX < FIELD_SIZE; fieldX++) {
            int worldX = startX + fieldX;
            for (int fieldZ = 0; fieldZ < FIELD_SIZE; fieldZ++) {
                int fieldIndex = (fieldX * FIELD_SIZE) + fieldZ;
                target[fieldIndex] = B.isFluid(stream.get(worldX, startZ + fieldZ))
                        && Math.round(surfaceHeights[fieldIndex]) < roundedFluidHeight;
            }
        }
    }

    private CaveDensityGrid densityGrid(Engine engine) {
        synchronized (profileCarverLock) {
            if (densityGrid == null) {
                densityGrid = new CaveDensityGrid(engine.getHeight());
            }
            return densityGrid;
        }
    }

    private IrisCaveCarver3D getCarver(IrisCaveProfile profile) {
        IrisCaveCarver3D carver = profileCarvers.get(profile);
        if (carver != null) {
            return carver;
        }

        Engine engine = getEngineMantle().getEngine();
        IrisCaveCarver3D createdCarver = new IrisCaveCarver3D(engine, profile, densityGrid(engine), recordMetrics, probe);
        synchronized (profileCarverLock) {
            IrisCaveCarver3D published = profileCarvers.get(profile);
            if (published != null) {
                return published;
            }

            Map<IrisCaveProfile, IrisCaveCarver3D> updated = new IdentityHashMap<>(profileCarvers);
            updated.put(profile, createdCarver);
            profileCarvers = updated;
            return createdCarver;
        }
    }

    private boolean isProfileEnabled(IrisCaveProfile profile) {
        return profile != null && profile.isEnabled();
    }

    protected int computeRadius() {
        return 1;
    }

    @Override
    public int getWriteRadius() {
        return 0;
    }

    static int[] prepareChunkSurfaceHeights(int chunkX, int chunkZ, ChunkContext context, int[] scratch,
                                            double[] heightSamples) {
        int[] surfaceHeights = scratch;
        int baseX = PowerOfTwoCoordinates.chunkToBlock(chunkX);
        int baseZ = PowerOfTwoCoordinates.chunkToBlock(chunkZ);
        ProceduralStream<Double> naturalHeight = context.getComplex().getNaturalHeightStream();
        double[] cachedChunkHeights = null;
        if (naturalHeight instanceof ChunkFillableDoubleStream2D cachedHeightStream) {
            cachedChunkHeights = heightSamples;
            cachedHeightStream.fillChunkDoubles(baseX, baseZ, cachedChunkHeights);
        }
        for (int localX = 0; localX < CHUNK_SIZE; localX++) {
            int worldX = baseX + localX;
            for (int localZ = 0; localZ < CHUNK_SIZE; localZ++) {
                int worldZ = baseZ + localZ;
                int columnIndex = PowerOfTwoCoordinates.packLocal16(localX, localZ);
                if (cachedChunkHeights != null) {
                    surfaceHeights[columnIndex] = (int) Math.round(cachedChunkHeights[(localZ << 4) + localX]);
                    continue;
                }
                surfaceHeights[columnIndex] = (int) Math.round(naturalHeight.getDouble(worldX, worldZ));
            }
        }
        return surfaceHeights;
    }

    private static int compareByCarveOrder(WeightedProfile a, WeightedProfile b) {
        int weightOrder = Double.compare(a.averageWeight, b.averageWeight);
        if (weightOrder != 0) {
            return weightOrder;
        }
        return Integer.compare(a.sequence, b.sequence);
    }

    private static double computeAverageWeight(double[] weights) {
        if (weights == null || weights.length == 0) {
            return 0D;
        }
        double sum = 0D;
        for (double weight : weights) {
            sum += weight;
        }
        return sum / CHUNK_AREA;
    }

    private static double clampWeight(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0D;
        }
        if (value <= 0D) {
            return 0D;
        }
        if (value >= 1D) {
            return 1D;
        }
        return value;
    }

    private static final class WeightedProfile {
        private final IrisCaveProfile profile;
        private final double[] columnWeights;
        private final double averageWeight;
        private final IrisRange worldYRange;
        private final int sequence;
        private final int[] roof;

        private WeightedProfile(IrisCaveProfile profile, double[] columnWeights, double averageWeight,
                                IrisRange worldYRange, int sequence, int[] roof) {
            this.roof = roof;
            this.profile = profile;
            this.columnWeights = columnWeights;
            this.averageWeight = averageWeight;
            this.worldYRange = worldYRange;
            this.sequence = sequence;
        }
    }

    private static final class BlendScratch {
        private final IrisCaveProfile[] profileField = new IrisCaveProfile[FIELD_SIZE * FIELD_SIZE];
        private final IrisCaveProfile[] kernelProfiles = new IrisCaveProfile[KERNEL_SIZE];
        private final double[] kernelProfileWeights = new double[KERNEL_SIZE];
        private final IdentityHashMap<IrisCaveProfile, double[]> columnProfileWeights = new IdentityHashMap<>();
        private final List<double[]> weightBuffers = new ArrayList<>();
        private final List<IrisCaveProfile> profileOrder = new ArrayList<>();
        private final double[] fieldSurfaceHeights = new double[FIELD_SIZE * FIELD_SIZE];
        private final double[] fieldFluidHeights = new double[FIELD_SIZE * FIELD_SIZE];
        private final boolean[] fieldHasFluid = new boolean[FIELD_SIZE * FIELD_SIZE];
        private final long[] surfaceFluidBoundaries = new long[CHUNK_AREA];
        private final IrisRegion[] fieldRegions = new IrisRegion[FIELD_SIZE * FIELD_SIZE];
        private final IrisBiome[] fieldSurfaceBiomes = new IrisBiome[FIELD_SIZE * FIELD_SIZE];
        private final IrisBiome[] fieldCaveBiomes = new IrisBiome[FIELD_SIZE * FIELD_SIZE];
        private final int[] chunkSurfaceHeights = new int[CHUNK_AREA];
        private final double[] chunkSurfaceHeightSamples = new double[CHUNK_AREA];
        private final int[] caveCeilingField = new int[CaveCeilingMask.FIELD * CaveCeilingMask.FIELD];
        private final int[] caveCeilings = new int[CHUNK_AREA];
        private final double[][] neighbourHeights = new double[NEIGHBOURS][CHUNK_AREA];
        private final Object[][] neighbourObjects = new Object[NEIGHBOURS][CHUNK_AREA];
        private final long[][] neighbourSubmerged = new long[NEIGHBOURS][4];
        private int nextWeightBuffer;
        private double[] landRoom;

        private double[] acquireWeights() {
            if (nextWeightBuffer < weightBuffers.size()) {
                double[] weights = weightBuffers.get(nextWeightBuffer++);
                Arrays.fill(weights, 0D);
                return weights;
            }
            double[] weights = new double[CHUNK_AREA];
            if (weightBuffers.size() < MAX_POOLED_WEIGHT_BUFFERS) {
                weightBuffers.add(weights);
                nextWeightBuffer++;
            }
            return weights;
        }

        private void release() {
            Arrays.fill(profileField, null);
            Arrays.fill(kernelProfiles, null);
            Arrays.fill(fieldRegions, null);
            Arrays.fill(fieldSurfaceBiomes, null);
            Arrays.fill(fieldCaveBiomes, null);
            for (Object[] objects : neighbourObjects) {
                Arrays.fill(objects, null);
            }
            columnProfileWeights.clear();
            profileOrder.clear();
            nextWeightBuffer = 0;
            landRoom = null;
        }
    }
}
