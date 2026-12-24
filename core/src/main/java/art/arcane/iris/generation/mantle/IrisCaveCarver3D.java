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

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationCounter;
import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.iris.generation.cave.field.CaveWallRelief;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import art.arcane.volmlib.util.noise.program.NoiseScratch;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

public class IrisCaveCarver3D {
    private static final byte LIQUID_AIR = 0;
    private static final byte LIQUID_FLUID = 1;
    private static final byte LIQUID_LAVA = 2;
    private static final byte LIQUID_FORCED_AIR = 3;
    private static final int ADAPTIVE_MIN_PLANE_COLUMNS = 16;
    private static final int ADAPTIVE_DEEP_SAMPLE_STEP = 8;
    private static final double ADAPTIVE_LOCAL_RANGE_SCALE = 0.125D;
    private static final double ADAPTIVE_DEEP_MARGIN_BOOST = 0.015D;
    private static final int SURFACE_CEILING_FADE_DEPTH = 12;
    private static final double SURFACE_CEILING_SOLID_EPSILON = 0.000001D;

    private static final byte DENSITY_CARVE = 1;
    private static final byte DENSITY_FLUID = 2;
    private static final int MINIMUM_PARALLEL_DENSITY_CELLS = 16_384;
    private static final int MAXIMUM_DENSITY_WORKERS = 4;
    private static final int[] LATTICE_TILE_OFFSETS = {0, 1, 16, 17};
    private static final int[] CELL_CORNER_MASKS = {0b000011011, 0b000110110, 0b011011000, 0b110110000};
    private static final long[] CELL_Z_MASKS = {0x00FF00FF00FF00FFL, 0xFF00FF00FF00FF00L};
    private static final LongAdder SOLID_CELLS = new LongAdder();
    private static final LongAdder OPEN_CELLS = new LongAdder();
    private static final LongAdder MIXED_CELLS = new LongAdder();
    private static final LongAdder EXACT_ROWS = new LongAdder();
    private static final double WARP_B_OFFSET_X = 31.37D;
    private static final double WARP_B_OFFSET_Y = 17.21D;
    private static final double WARP_B_OFFSET_Z = 23.91D;

    private final Engine engine;
    private final IrisData data;
    private final PackRuntime runtime;
    private final IrisCaveProfile profile;
    private final NoiseProgram baseDensity;
    private final NoiseProgram detailDensity;
    private final NoiseProgram warpDensity;
    private final CNG surfaceBreakDensity;
    private final RNG thresholdRng;
    private final CaveFieldModuleState[] modules;
    private final double inverseNormalization;
    private final MatterCavern carveAir;
    private final MatterCavern carveFluid;
    private final MatterCavern carveLava;
    private final MatterCavern carveForcedAir;
    private final double normalizationFactor;
    private final double baseWeight;
    private final double detailWeight;
    private final double detailMinContribution;
    private final double detailMaxContribution;
    private final double warpStrength;
    private final boolean hasWarp;
    private final boolean hasModules;
    private final int warpResolution;
    private final boolean allowFluid;
    private final boolean fluidRequiresFloor;
    private final int fluidMinDepthBelowSurface;
    private final int fluidHeight;
    private final int aquiferCeilingY;
    private final boolean parallelDensity;
    private final int verticalDensityStep;
    private final int worldMinimumY;
    private final int densityMaximumY;
    private final boolean recordMetrics;
    private final CaveProbe probe;
    private final CaveWallRelief wallRelief;
    private final CaveDensityGrid densityGrid;
    private final CaveDensityGrid.Owner densityOwner;
    private final CaveDensityGrid.Owner warpOwner;

    public IrisCaveCarver3D(Engine engine, IrisCaveProfile profile) {
        this(engine, profile, new CaveDensityGrid(engine.getHeight()));
    }

    IrisCaveCarver3D(Engine engine, IrisCaveProfile profile, CaveDensityGrid densityGrid) {
        this(engine, profile, densityGrid, true);
    }

    IrisCaveCarver3D(Engine engine, IrisCaveProfile profile, CaveDensityGrid densityGrid, boolean recordMetrics) {
        this(engine, profile, densityGrid, recordMetrics, null);
    }

    IrisCaveCarver3D(Engine engine, IrisCaveProfile profile, CaveDensityGrid densityGrid, boolean recordMetrics, CaveProbe probe) {
        this.probe = probe;
        this.recordMetrics = recordMetrics;
        this.engine = engine;
        this.densityGrid = densityGrid;
        this.data = engine.getData();
        this.runtime = PackRuntime.of(engine, data);
        this.profile = profile;
        this.carveAir = new MatterCavern(true, profile.getBiome(), LIQUID_AIR);
        this.carveFluid = new MatterCavern(true, profile.getBiome(), LIQUID_FLUID);
        this.carveLava = new MatterCavern(true, profile.getBiome(), LIQUID_LAVA);
        this.carveForcedAir = new MatterCavern(true, profile.getBiome(), LIQUID_FORCED_AIR);
        List<CaveFieldModuleState> moduleStates = new ArrayList<>();

        RNG baseRng = new RNG(engine.getSeedManager().getCarve());
        wallRelief = engine.getDimension().isVaryCaveWalls()
                ? new CaveWallRelief(engine.getSeedManager().getCarve()) : null;
        this.baseDensity = NoiseProgram.compileSigned3D(profile.getBaseDensityStyle().create(baseRng.nextParallelRNG(934_447), runtime));
        this.detailDensity = NoiseProgram.compileSigned3D(profile.getDetailDensityStyle().create(baseRng.nextParallelRNG(612_991), runtime));
        this.warpDensity = NoiseProgram.compileSigned3D(profile.getWarpStyle().create(baseRng.nextParallelRNG(770_713), runtime));
        this.surfaceBreakDensity = profile.getSurfaceBreakStyle().create(baseRng.nextParallelRNG(341_219), runtime);
        this.thresholdRng = baseRng.nextParallelRNG(489_112);
        this.baseWeight = profile.getBaseWeight();
        this.detailWeight = profile.getDetailWeight();
        this.warpStrength = profile.getWarpStrength();
        this.hasWarp = this.warpStrength > 0D;
        this.warpResolution = 2;
        this.allowFluid = profile.isAllowFluid();
        this.fluidRequiresFloor = profile.isFluidRequiresFloor();
        this.fluidMinDepthBelowSurface = Math.max(0, profile.getFluidMinDepthBelowSurface());
        this.fluidHeight = engine.getDimension().getFluidHeight();
        this.aquiferCeilingY = engine.getHeight() - 1;

        double weight = Math.abs(baseWeight) + Math.abs(detailWeight);
        int index = 0;
        for (IrisCaveFieldModule module : profile.getModules()) {
            CNG moduleDensity = module.getStyle().create(baseRng.nextParallelRNG(1_000_003L + (index * 65_537L)), runtime);
            CaveFieldModuleState state = new CaveFieldModuleState(module, NoiseProgram.compileSigned3D(moduleDensity));
            moduleStates.add(state);
            weight += Math.abs(state.weight);
            index++;
        }

        this.modules = moduleStates.toArray(new CaveFieldModuleState[0]);
        double normalization = weight <= 0 ? 1 : weight;
        normalizationFactor = normalization;
        inverseNormalization = 1D / normalization;
        hasModules = modules.length > 0;
        detailMinContribution = -detailWeight;
        detailMaxContribution = detailWeight;
        parallelDensity = fixedDensityStyles(profile);
        verticalDensityStep = parallelDensity ? Math.max(1, engine.getDimension().getCaveDensitySamplingStep()) : 1;
        worldMinimumY = engine.getWorld().minHeight();
        densityMaximumY = engine.getWorld().getHeight() - 1;
        CaveFieldKey warpKey = CaveFieldKey.of(warpDensity);
        warpOwner = densityGrid.owner(new WarpFieldKey(warpKey));
        densityOwner = densityGrid.owner(new DensityFieldKey(hasWarp, warpKey, Double.doubleToRawLongBits(warpStrength),
                CaveFieldKey.of(baseDensity), Double.doubleToRawLongBits(baseWeight), CaveFieldKey.of(detailDensity),
                Double.doubleToRawLongBits(detailWeight), Double.doubleToRawLongBits(inverseNormalization),
                moduleFieldKeys(modules)));
    }

    private static List<ModuleFieldKey> moduleFieldKeys(CaveFieldModuleState[] modules) {
        List<ModuleFieldKey> keys = new ArrayList<>(modules.length);
        for (CaveFieldModuleState module : modules) {
            keys.add(new ModuleFieldKey(CaveFieldKey.of(module.density), module.minY, module.maxY,
                    Double.doubleToRawLongBits(module.weight), Double.doubleToRawLongBits(module.threshold), module.invert));
        }
        return List.copyOf(keys);
    }

    public static CellCounters cellCounters() {
        return new CellCounters(SOLID_CELLS.sum(), OPEN_CELLS.sum(), MIXED_CELLS.sum(), EXACT_ROWS.sum());
    }

    public int carve(MantleWriter writer, int chunkX, int chunkZ) {
        return carve(writer, chunkX, chunkZ, null, 0D, 0D, null, null);
    }

    public int carve(
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            double[] columnWeights,
            double minWeight,
            double thresholdPenalty
    ) {
        return carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty, null, null);
    }

    public int carve(
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            double[] columnWeights,
            double minWeight,
            double thresholdPenalty,
            IrisRange worldYRange
    ) {
        return carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty, worldYRange, null);
    }

    public int carve(
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            double[] columnWeights,
            double minWeight,
            double thresholdPenalty,
            IrisRange worldYRange,
            int[] precomputedSurfaceHeights
    ) {
        return carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty, worldYRange, precomputedSurfaceHeights, null);
    }

    public int carve(
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            double[] columnWeights,
            double minWeight,
            double thresholdPenalty,
            IrisRange worldYRange,
            int[] precomputedSurfaceHeights,
            IrisRange overrideVerticalRange
    ) {
        CaveFluidSupportPlan fluidSupportPlan = new CaveFluidSupportPlan();
        int carved = carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty,
                worldYRange, precomputedSurfaceHeights, null, null, null, overrideVerticalRange, fluidSupportPlan, WaterCaveCorridor.NONE);
        fluidSupportPlan.resolve(writer.acquireChunk(chunkX, chunkZ));
        return carved;
    }

    int carve(
            MantleWriter writer,
            int chunkX,
            int chunkZ,
            double[] columnWeights,
            double minWeight,
            double thresholdPenalty,
            IrisRange worldYRange,
            int[] precomputedSurfaceHeights,
            long[] surfaceFluidBoundaries,
            int[] columnCeilings,
            int[] cutOffCeilings,
            IrisRange overrideVerticalRange,
            CaveFluidSupportPlan fluidSupportPlan,
            WaterCaveCorridor corridor
    ) {
        PrecisionStopwatch applyStopwatch = PrecisionStopwatch.start();
        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        try {
            if (columnWeights == null || columnWeights.length < 256) {
                columnWeights = scratch.fullWeights;
            }

            double resolvedMinWeight = Math.max(0D, Math.min(1D, minWeight));
            double resolvedThresholdPenalty = Math.max(0D, thresholdPenalty);
            int worldHeight = writer.getMantle().getWorldHeight();
            IrisRange effectiveVerticalRange = overrideVerticalRange != null ? overrideVerticalRange : profile.getVerticalRange();
            int minY = Math.max(0, (int) Math.floor(effectiveVerticalRange.getMin()));
            int maxY = Math.min(worldHeight - 1, (int) Math.ceil(effectiveVerticalRange.getMax()));
            if (worldYRange != null) {
                int worldMinHeight = engine.getWorld().minHeight();
                int rangeMinY = (int) Math.floor(worldYRange.getMin() - worldMinHeight);
                int rangeMaxY = (int) Math.ceil(worldYRange.getMax() - worldMinHeight);
                minY = Math.max(minY, rangeMinY);
                maxY = Math.min(maxY, rangeMaxY);
            }
            int sampleStep = Math.max(1, profile.getSampleStep());
            boolean exactSampling = sampleStep <= 2;
            boolean adaptiveSampling = exactSampling && profile.isAdaptiveSampling();
            int adaptiveSampleStep = Math.max(2, profile.getAdaptiveSampleStep());
            double adaptiveThresholdMargin = Math.max(0D, profile.getAdaptiveThresholdMargin());
            int surfaceClearance = Math.max(0, profile.getSurfaceClearance());
            int surfaceBreakDepth = Math.max(0, profile.getSurfaceBreakDepth());
            double surfaceBreakNoiseThreshold = profile.getSurfaceBreakNoiseThreshold();
            double surfaceBreakThresholdBoost = Math.max(0, profile.getSurfaceBreakThresholdBoost());
            boolean allowSurfaceBreak = profile.isAllowSurfaceBreak();
            if (maxY < minY) {
                return 0;
            }

            MantleChunk<Matter> chunk = writer.acquireChunk(chunkX, chunkZ);
            if (chunk == null) {
                return 0;
            }

            int x0 = PowerOfTwoCoordinates.chunkToBlock(chunkX);
            int z0 = PowerOfTwoCoordinates.chunkToBlock(chunkZ);
            scratch.originX = x0;
            scratch.originZ = z0;
            scratch.corridor = corridor;
            int[] columnMaxY = scratch.columnMaxY;
            int[] fluidMaxY = scratch.fluidMaxY;
            int[] surfaceBreakFloorY = scratch.surfaceBreakFloorY;
            boolean[] surfaceBreakColumn = scratch.surfaceBreakColumn;
            boolean[] surfaceCeilingColumn = scratch.surfaceCeilingColumn;
            double[] columnThreshold = scratch.columnThreshold;
            double[] clampedWeights = scratch.clampedColumnWeights;
            double[] verticalEdgeFade = prepareVerticalEdgeFadeTable(scratch, minY, maxY);
            prepareSurfaceClosureThresholdTable(scratch, minY, maxY);
            MatterCavern[] matterByY = prepareMatterByYTable(scratch, minY, maxY);
            prepareSectionCaches(scratch, minY, maxY);

            // IrisStyledRange.get() resolves its CNG per call, which costs a cache-key allocation,
            // a capturing lambda and a shared LRU touch. The CNG is constant for (thresholdRng, data),
            // so resolve it once here and replicate the min==max / isFlat short circuits verbatim.
            IrisStyledRange densityThreshold = profile.getDensityThreshold();
            double thresholdMin = densityThreshold.getMin();
            double thresholdMax = densityThreshold.getMax();
            double thresholdBias = profile.getThresholdBias();
            CNG thresholdDensity = null;
            double constantThreshold = 0D;
            if (thresholdMin == thresholdMax) {
                constantThreshold = thresholdMin;
            } else if (densityThreshold.getStyle().isFlat()) {
                constantThreshold = M.lerp(thresholdMin, thresholdMax, 0.5);
            } else {
                thresholdDensity = densityThreshold.getStyle().create(thresholdRng, runtime);
            }

            for (int lx = 0; lx < 16; lx++) {
                int x = x0 + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = z0 + lz;
                    int index = PowerOfTwoCoordinates.packLocal16(lx, lz);
                    clampedWeights[index] = clampColumnWeight(columnWeights[index]);
                    if (clampedWeights[index] <= resolvedMinWeight) {
                        columnMaxY[index] = minY - 1;
                        continue;
                    }
                    double edge = wallRelief == null ? 0D : 1D - clampedWeights[index];
                    scratch.wallRelief[index] = resolvedThresholdPenalty * edge * 1.45;
                    int columnSurfaceY;
                    if (precomputedSurfaceHeights != null && precomputedSurfaceHeights.length > index) {
                        columnSurfaceY = precomputedSurfaceHeights[index];
                    } else {
                        columnSurfaceY = Engine.hostHeight(engine, x, z, true);
                    }
                    int unclampedClearanceTopY = columnSurfaceY - surfaceClearance;
                    int clearanceTopY = Math.min(maxY, Math.max(minY, unclampedClearanceTopY));
                    boolean breakColumn = allowSurfaceBreak
                            && surfaceBreakDensity.noiseFastSigned2D(x, z) >= surfaceBreakNoiseThreshold;
                    int columnTopY = breakColumn
                            ? Math.min(maxY, Math.max(minY, columnSurfaceY))
                            : clearanceTopY;
                    boolean masked = columnCeilings != null && columnCeilings[index] < columnTopY;

                    int shapedTopY = masked ? columnCeilings[index] : columnTopY;
                    columnMaxY[index] = cutOffCeilings == null ? shapedTopY : Math.min(shapedTopY, cutOffCeilings[index]);
                    fluidMaxY[index] = allowFluid
                            ? Math.min(fluidHeight, columnSurfaceY - fluidMinDepthBelowSurface)
                            : Integer.MIN_VALUE;
                    surfaceBreakFloorY[index] = Math.max(minY, columnSurfaceY - surfaceBreakDepth);
                    surfaceBreakColumn[index] = breakColumn && !masked;
                    surfaceCeilingColumn[index] = masked || !breakColumn && unclampedClearanceTopY <= maxY;
                    columnThreshold[index] = (thresholdDensity == null
                            ? constantThreshold
                            : thresholdDensity.fitDouble(thresholdMin, thresholdMax, x, z)) - thresholdBias;
                    // Close the last sliver of a profile before it runs out of sampled neighbours.
                    if (edge > 0.6) {
                        double outer = (edge - 0.6) / 0.4;
                        columnThreshold[index] -= resolvedThresholdPenalty * 3D * outer * outer;
                    }
                }
            }

            int carved;
            if (exactSampling) {
                if (adaptiveSampling) {
                    carved = carvePassAdaptive(
                            scratch,
                            chunk,
                            x0,
                            z0,
                            minY,
                            maxY,
                            adaptiveSampleStep,
                            adaptiveThresholdMargin,
                            surfaceBreakThresholdBoost,
                            columnMaxY,
                            fluidMaxY,
                            surfaceFluidBoundaries,
                            surfaceBreakFloorY,
                            surfaceBreakColumn,
                            columnThreshold,
                            clampedWeights,
                            verticalEdgeFade,
                            matterByY,
                            fluidRequiresFloor ? fluidSupportPlan : null,
                            resolvedMinWeight,
                            resolvedThresholdPenalty,
                            0D,
                            false
                    );
                } else {
                    carved = carvePassExact(
                            scratch,
                            chunk,
                            x0,
                            z0,
                            minY,
                            maxY,
                            surfaceBreakThresholdBoost,
                            columnMaxY,
                            fluidMaxY,
                            surfaceFluidBoundaries,
                            surfaceBreakFloorY,
                            surfaceBreakColumn,
                            columnThreshold,
                            clampedWeights,
                            verticalEdgeFade,
                            matterByY,
                            fluidRequiresFloor ? fluidSupportPlan : null,
                            resolvedMinWeight,
                            resolvedThresholdPenalty,
                            0D,
                            false
                    );
                }
            } else {
                int latticeStep = sampleStep;
                carved = carvePassLattice(
                        scratch,
                        chunk,
                        x0,
                        z0,
                        minY,
                        maxY,
                        latticeStep,
                        surfaceBreakThresholdBoost,
                        columnMaxY,
                        fluidMaxY,
                        surfaceFluidBoundaries,
                        surfaceBreakFloorY,
                        surfaceBreakColumn,
                        columnThreshold,
                        clampedWeights,
                        verticalEdgeFade,
                        matterByY,
                        fluidRequiresFloor ? fluidSupportPlan : null,
                        resolvedMinWeight,
                        resolvedThresholdPenalty,
                        0D,
                        false
                );
                if (carved == 0 && hasFallbackCandidates(columnMaxY, clampedWeights, minY, resolvedMinWeight)) {
                    carved += carvePassFallback(
                            scratch,
                            chunk,
                            x0,
                            z0,
                            minY,
                            maxY,
                            sampleStep,
                            surfaceBreakThresholdBoost,
                            columnMaxY,
                            fluidMaxY,
                            surfaceFluidBoundaries,
                            surfaceBreakFloorY,
                            surfaceBreakColumn,
                            columnThreshold,
                            clampedWeights,
                            verticalEdgeFade,
                            matterByY,
                            fluidRequiresFloor ? fluidSupportPlan : null,
                            resolvedMinWeight,
                            resolvedThresholdPenalty,
                            0D,
                            false
                    );
                }
            }

            return carved;
        } finally {
            scratch.release();
            if (recordMetrics) engine.getMetrics().getCarveApply().put(applyStopwatch.getMilliseconds());
        }
    }

    private static boolean fixedDensityStyles(IrisCaveProfile profile) {
        if (!fixedStyle(profile.getBaseDensityStyle()) || !fixedStyle(profile.getDetailDensityStyle())
                || !fixedStyle(profile.getWarpStyle()) || !fixedStyle(profile.getSurfaceBreakStyle())
                || !fixedStyle(profile.getDensityThreshold().getStyle())) {
            return false;
        }
        for (IrisCaveFieldModule module : profile.getModules()) {
            if (!fixedStyle(module.getStyle())) {
                return false;
            }
        }
        return true;
    }

    private static boolean fixedStyle(IrisGeneratorStyle style) {
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getExpression() != null) {
                return false;
            }
        }
        return true;
    }

    private byte[] classifyPassParallel(DensityPass pass) {
        int height = pass.maximumY() - pass.minimumY() + 1;
        if (!parallelDensity || height < 64
                || (long) height * pass.columnCount() < MINIMUM_PARALLEL_DENSITY_CELLS
                || !(Thread.currentThread() instanceof ForkJoinWorkerThread worker)) {
            return null;
        }
        ForkJoinPool pool = worker.getPool();
        int workers = Math.min(MAXIMUM_DENSITY_WORKERS, pool.getParallelism());
        if (workers < 2) {
            return null;
        }
        byte[] classified = new byte[Math.multiplyExact(height, 256)];
        int rows = Math.ceilDiv(height, workers);
        ArrayList<Runnable> tasks = new ArrayList<>(workers);
        for (int index = 0; index < workers; index++) {
            int minimumY = pass.minimumY() + index * rows;
            int maximumY = Math.min(pass.maximumY(), minimumY + rows - 1);
            if (minimumY <= maximumY) {
                tasks.add(pass.cellKernel()
                        ? () -> classifyCellRows(pass, minimumY, maximumY, classified)
                        : () -> classifyRows(pass, minimumY, maximumY, classified));
            }
        }
        runDensityTasks(tasks, pool);
        return classified;
    }

    private void classifyRows(DensityPass pass, int minimumY, int maximumY, byte[] classified) {
        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        try {
            classifyRows(scratch, pass, minimumY, maximumY, classified);
        } finally {
            scratch.release();
        }
    }

    private void classifyRows(CaveCarveScratch scratch, DensityPass pass, int minimumY, int maximumY, byte[] classified) {
        for (int y = minimumY; y <= maximumY; y++) {
            int count = 0;
            for (int index = 0; index < pass.columnCount(); index++) {
                int column = pass.columns()[index];
                if (pass.columnTops()[index] < y
                        || SurfaceFluidBoundaryPlan.protects(pass.fluidBoundaries(), column, y)) {
                    continue;
                }
                double threshold = pass.thresholds()[column];
                if (pass.surfaceBreakColumns()[column] && y >= pass.surfaceBreakFloors()[column]) {
                    threshold += pass.surfaceBreakBoost();
                }
                threshold -= pass.verticalFade()[y - pass.minimumY()];
                threshold = applyBoundaryFade(pass.sourceScratch(), threshold, column, y, pass.minimumY());
                scratch.planeColumnIndices[count] = column;
                scratch.planeThresholdLimit[count++] = threshold * normalizationFactor;
            }
            if (count == 0) {
                continue;
            }
            if (pass.adaptiveStep() == 0) {
                classifyDensityPlane(scratch, pass.x(), pass.z(), y, scratch.planeColumnIndices,
                        scratch.planeThresholdLimit, count, scratch.planeCarve);
            } else {
                classifyDensityPlaneAdaptive(scratch, pass.x(), pass.z(), y, scratch.planeColumnIndices,
                        scratch.planeThresholdLimit, count, scratch.planeCarve,
                        pass.adaptiveStep(), pass.adaptiveMargin());
            }
            int offset = (y - pass.minimumY()) * 256;
            for (int index = 0; index < count; index++) {
                if (!scratch.planeCarve[index]) {
                    continue;
                }
                int column = scratch.planeColumnIndices[index];
                double threshold = scratch.planeThresholdLimit[index] * inverseNormalization;
                MatterCavern matter = resolveMatter(scratch, pass.matterByY()[y - pass.minimumY()],
                        pass.x() + PowerOfTwoCoordinates.unpackLocal16X(column), y, pass.z() + (column & 15),
                        column, pass.fluidTops(), threshold);
                classified[offset + column] = matter == carveFluid
                        ? DENSITY_CARVE | DENSITY_FLUID : DENSITY_CARVE;
            }
        }
    }

    private double[] sampleLatticeParallel(
            int x, int z, int minimumY, int maximumY, int step, double[] thresholds, int[] tops
    ) {
        int rows = (maximumY - minimumY) / step + 1;
        if (!parallelDensity || rows < 64
                || !(Thread.currentThread() instanceof ForkJoinWorkerThread worker)) {
            return null;
        }
        ForkJoinPool pool = worker.getPool();
        int workers = Math.min(MAXIMUM_DENSITY_WORKERS, pool.getParallelism());
        if (workers < 2) {
            return null;
        }
        int[] tileTops = new int[64];
        int samples = 0;
        for (int tile = 0; tile < 64; tile++) {
            int column = (tile >> 3) * 32 + (tile & 7) * 2;
            int top = Integer.MIN_VALUE;
            for (int offset : LATTICE_TILE_OFFSETS) {
                if (!Double.isNaN(thresholds[column + offset])) {
                    top = Math.max(top, tops[column + offset]);
                }
            }
            tileTops[tile] = top;
            if (top >= minimumY) {
                samples += (top - minimumY) / step + 1;
            }
        }
        if (samples < 4096) {
            return null;
        }
        double[] densities = new double[Math.multiplyExact(rows, 64)];
        LatticePass pass = new LatticePass(x, z, minimumY, step, rows, tileTops);
        int tilesPerWorker = Math.ceilDiv(64, workers);
        ArrayList<Runnable> tasks = new ArrayList<>(workers);
        for (int index = 0; index < workers; index++) {
            int firstTile = index * tilesPerWorker;
            int lastTile = Math.min(64, firstTile + tilesPerWorker);
            tasks.add(() -> sampleLatticeTiles(pass, firstTile, lastTile, densities));
        }
        runDensityTasks(tasks, pool);
        return densities;
    }

    private void sampleLatticeTiles(LatticePass pass, int firstTile, int lastTile, double[] densities) {
        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        try {
            sampleLatticeTiles(scratch, pass, firstTile, lastTile, densities);
        } finally {
            scratch.release();
        }
    }

    private void sampleLatticeTiles(CaveCarveScratch scratch, LatticePass pass, int firstTile, int lastTile,
                                    double[] densities) {
        for (int tile = firstTile; tile < lastTile; tile++) {
            int blockX = pass.x() + (tile >> 3) * 2;
            int blockZ = pass.z() + (tile & 7) * 2;
            int offset = tile * pass.rows();
            for (int y = pass.minimumY(); y <= pass.tileTops()[tile]; y += pass.step()) {
                densities[offset++] = sampleDensityOptimized(scratch, blockX, y, blockZ);
            }
        }
    }

    private static void copyClassifiedPlane(byte[] classified, int row, int[] columns, int count, boolean[] result) {
        int offset = row * 256;
        for (int index = 0; index < count; index++) {
            result[index] = (classified[offset + columns[index]] & DENSITY_CARVE) != 0;
        }
    }

    static void runDensityTasks(List<Runnable> work, ForkJoinPool pool) {
        ArrayList<DensityTask> tasks = new ArrayList<>(work.size());
        for (Runnable runnable : work) {
            tasks.add(new DensityTask(runnable));
        }
        Throwable failure = null;
        for (int index = 1; index < tasks.size(); index++) {
            try {
                pool.execute(tasks.get(index));
            } catch (RuntimeException | Error rejected) {
                failure = rejected;
                break;
            }
        }
        for (DensityTask task : tasks) {
            task.run();
        }
        boolean interrupted = Thread.interrupted();
        for (DensityTask task : tasks) {
            // Every task still unfinished here is already running on another worker, so a plain wait cannot starve
            // the pool and needs no compensating thread.
            boolean complete = false;
            while (!complete) {
                try {
                    task.complete.await();
                    complete = true;
                } catch (InterruptedException interruption) {
                    interrupted = true;
                }
            }
            if (task.failure != null) {
                if (failure == null) {
                    failure = task.failure;
                } else if (failure != task.failure) {
                    failure.addSuppressed(task.failure);
                }
            }
        }
        interrupted |= Thread.interrupted();
        if (interrupted) {
            Thread.currentThread().interrupt();
            InterruptedException interruption = new InterruptedException("Cave density classification interrupted.");
            if (failure == null) {
                failure = new IllegalStateException(interruption);
            } else {
                failure.addSuppressed(interruption);
            }
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
    }

    private record LatticePass(int x, int z, int minimumY, int step, int rows, int[] tileTops) {
    }

    private record DensityPass(
            int x, int z, int minimumY, int maximumY,
            int[] columns, int[] columnTops, int columnCount, double[] thresholds,
            long[] fluidBoundaries, boolean[] surfaceBreakColumns, int[] surfaceBreakFloors,
            double surfaceBreakBoost, double[] verticalFade, CaveCarveScratch sourceScratch,
            int adaptiveStep, double adaptiveMargin, int[] fluidTops, MatterCavern[] matterByY, boolean cellKernel
    ) {
    }

    public record CellCounters(long solidCells, long openCells, long mixedCells, long exactRows) {
        public long decided() {
            return solidCells + openCells;
        }

        public long evaluated() {
            return mixedCells;
        }

        public String machineLine() {
            return "IRIS_GENPROBE_CARVE_CELLS solid=" + solidCells + " open=" + openCells + " mixed=" + mixedCells
                    + " exact_rows=" + exactRows;
        }
    }

    private static final class DensityTask implements Runnable {
        private final Runnable work;
        private final AtomicBoolean claimed = new AtomicBoolean();
        private final CountDownLatch complete = new CountDownLatch(1);
        private Throwable failure;

        private DensityTask(Runnable work) {
            this.work = work;
        }

        @Override
        public void run() {
            if (!claimed.compareAndSet(false, true)) {
                return;
            }
            try {
                work.run();
            } catch (RuntimeException | Error failed) {
                failure = failed;
            } finally {
                complete.countDown();
            }
        }
    }

    private int carvePassExact(
            CaveCarveScratch scratch,
            MantleChunk<Matter> chunk,
            int x0,
            int z0,
            int minY,
            int maxY,
            double surfaceBreakThresholdBoost,
            int[] columnMaxY,
            int[] fluidMaxY,
            long[] surfaceFluidBoundaries,
            int[] surfaceBreakFloorY,
            boolean[] surfaceBreakColumn,
            double[] columnThreshold,
            double[] clampedWeights,
            double[] verticalEdgeFade,
            MatterCavern[] matterByY,
            CaveFluidSupportPlan fluidSupportPlan,
            double minWeight,
            double thresholdPenalty,
            double thresholdBoost,
            boolean skipExistingCarved
    ) {
        int carved = 0;
        double[] passThreshold = scratch.passThreshold;
        int[] activeColumnIndices = scratch.activeColumnIndices;
        int[] activeColumnTopY = scratch.activeColumnTopY;
        int activeColumnCount = 0;
        int activeMaxY = Integer.MIN_VALUE;

        for (int index = 0; index < 256; index++) {
            double columnWeight = clampedWeights[index];
            if (columnWeight <= minWeight || columnMaxY[index] < minY) {
                passThreshold[index] = Double.NaN;
                continue;
            }

            passThreshold[index] = columnThreshold[index] + thresholdBoost - ((1D - columnWeight) * thresholdPenalty);
            activeColumnIndices[activeColumnCount] = index;
            activeColumnTopY[activeColumnCount] = columnMaxY[index];
            activeMaxY = Math.max(activeMaxY, columnMaxY[index]);
            activeColumnCount++;
        }

        if (activeColumnCount == 0) {
            return 0;
        }

        int[] planeColumnIndices = scratch.planeColumnIndices;
        double[] planeThresholdLimit = scratch.planeThresholdLimit;
        boolean[] planeCarve = scratch.planeCarve;
        int minSection = PowerOfTwoCoordinates.floorDivPow2(minY, 4);
        int passMaxY = Math.min(maxY, activeMaxY);
        int maxSection = PowerOfTwoCoordinates.floorDivPow2(passMaxY, 4);

        byte[] classified = skipExistingCarved ? null : classifyPassParallel(new DensityPass(
                x0, z0, minY, passMaxY, activeColumnIndices, activeColumnTopY, activeColumnCount,
                passThreshold, surfaceFluidBoundaries, surfaceBreakColumn, surfaceBreakFloorY,
                surfaceBreakThresholdBoost, verticalEdgeFade, scratch, 0, 0D, fluidMaxY, matterByY, false));

        for (int sectionIndex = minSection; sectionIndex <= maxSection; sectionIndex++) {
            int sectionMinY = Math.max(minY, PowerOfTwoCoordinates.chunkToBlock(sectionIndex));
            int sectionMaxY = Math.min(passMaxY, PowerOfTwoCoordinates.chunkToBlock(sectionIndex) + 15);
            MatterSlice<MatterCavern> cavernSlice = resolveCavernSlice(scratch, chunk, sectionIndex);

            for (int y = sectionMinY; y <= sectionMaxY; y++) {
                int planeCount = 0;
                for (int activeIndex = 0; activeIndex < activeColumnCount; activeIndex++) {
                    if (activeColumnTopY[activeIndex] < y) {
                        continue;
                    }

                    int columnIndex = activeColumnIndices[activeIndex];
                    if (SurfaceFluidBoundaryPlan.protects(surfaceFluidBoundaries, columnIndex, y)) {
                        continue;
                    }
                    planeColumnIndices[planeCount] = columnIndex;
                    double localThreshold = passThreshold[columnIndex];
                    if (surfaceBreakColumn[columnIndex] && y >= surfaceBreakFloorY[columnIndex]) {
                        localThreshold += surfaceBreakThresholdBoost;
                    }
                    localThreshold -= verticalEdgeFade[y - minY];
                    localThreshold = applyBoundaryFade(scratch, localThreshold, columnIndex, y, minY);
                    planeThresholdLimit[planeCount] = localThreshold * normalizationFactor;
                    planeCount++;
                }

                if (planeCount == 0) {
                    continue;
                }

                if (classified == null) {
                    classifyDensityPlane(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
                } else {
                    copyClassifiedPlane(classified, y - minY, planeColumnIndices, planeCount, planeCarve);
                }
                int fadeIndex = y - minY;
                int localY = y & 15;
                MatterCavern verticalMatter = matterByY[fadeIndex];

                if (skipExistingCarved) {
                    for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
                        if (!planeCarve[planeIndex]) {
                            continue;
                        }

                        int columnIndex = planeColumnIndices[planeIndex];
                        int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
                        int localZ = columnIndex & 15;
                        if (cavernSlice.get(localX, localY, localZ) != null) {
                            continue;
                        }

                        double localThreshold = planeThresholdLimit[planeIndex] * inverseNormalization;
                        MatterCavern matter = resolveMatter(scratch, verticalMatter, x0 + localX, y, z0 + localZ,
                                columnIndex, fluidMaxY, localThreshold);
                        writeCavern(cavernSlice, localX, y, localZ, matter, fluidSupportPlan);
                        carved++;
                    }
                    continue;
                }

                for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
                    if (!planeCarve[planeIndex]) {
                        continue;
                    }

                    int columnIndex = planeColumnIndices[planeIndex];
                    int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
                    int localZ = columnIndex & 15;
                    double localThreshold = planeThresholdLimit[planeIndex] * inverseNormalization;
                    MatterCavern matter = classified == null
                            ? resolveMatter(scratch, verticalMatter, x0 + localX, y, z0 + localZ,
                                    columnIndex, fluidMaxY, localThreshold)
                            : (classified[fadeIndex * 256 + columnIndex] & DENSITY_FLUID) != 0
                                    ? carveFluid : verticalMatter;
                    writeCavern(cavernSlice, localX, y, localZ, matter, fluidSupportPlan);
                    carved++;
                }
            }
        }

        return carved;
    }

    private int carvePassAdaptive(
            CaveCarveScratch scratch,
            MantleChunk<Matter> chunk,
            int x0,
            int z0,
            int minY,
            int maxY,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double surfaceBreakThresholdBoost,
            int[] columnMaxY,
            int[] fluidMaxY,
            long[] surfaceFluidBoundaries,
            int[] surfaceBreakFloorY,
            boolean[] surfaceBreakColumn,
            double[] columnThreshold,
            double[] clampedWeights,
            double[] verticalEdgeFade,
            MatterCavern[] matterByY,
            CaveFluidSupportPlan fluidSupportPlan,
            double minWeight,
            double thresholdPenalty,
            double thresholdBoost,
            boolean skipExistingCarved
    ) {
        int carved = 0;
        double[] passThreshold = scratch.passThreshold;
        int[] activeColumnIndices = scratch.activeColumnIndices;
        int[] activeColumnTopY = scratch.activeColumnTopY;
        int activeColumnCount = 0;
        int activeMaxY = Integer.MIN_VALUE;

        for (int index = 0; index < 256; index++) {
            double columnWeight = clampedWeights[index];
            if (columnWeight <= minWeight || columnMaxY[index] < minY) {
                passThreshold[index] = Double.NaN;
                continue;
            }

            passThreshold[index] = columnThreshold[index] + thresholdBoost - ((1D - columnWeight) * thresholdPenalty);
            activeColumnIndices[activeColumnCount] = index;
            activeColumnTopY[activeColumnCount] = columnMaxY[index];
            activeMaxY = Math.max(activeMaxY, columnMaxY[index]);
            activeColumnCount++;
        }

        if (activeColumnCount == 0) {
            return 0;
        }

        int[] planeColumnIndices = scratch.planeColumnIndices;
        double[] planeThresholdLimit = scratch.planeThresholdLimit;
        boolean[] planeCarve = scratch.planeCarve;
        int minSection = PowerOfTwoCoordinates.floorDivPow2(minY, 4);
        int passMaxY = Math.min(maxY, activeMaxY);
        int maxSection = PowerOfTwoCoordinates.floorDivPow2(passMaxY, 4);
        int effectiveAdaptiveSampleStep = Math.max(adaptiveSampleStep, ADAPTIVE_DEEP_SAMPLE_STEP);
        double effectiveAdaptiveThresholdMargin = resolveAdaptivePlaneThresholdMargin(
                adaptiveThresholdMargin,
                adaptiveSampleStep,
                effectiveAdaptiveSampleStep
        );
        boolean cellKernel = !skipExistingCarved && usesCellKernel(effectiveAdaptiveSampleStep);
        if (cellKernel) {
            prepareCellPlan(scratch, x0, z0, minY, passMaxY, activeColumnIndices, activeColumnCount,
                    surfaceFluidBoundaries, surfaceBreakThresholdBoost);
        }

        byte[] classified = skipExistingCarved ? null : classifyPassParallel(new DensityPass(
                x0, z0, minY, passMaxY, activeColumnIndices, activeColumnTopY, activeColumnCount,
                passThreshold, surfaceFluidBoundaries, surfaceBreakColumn, surfaceBreakFloorY,
                surfaceBreakThresholdBoost, verticalEdgeFade, scratch, effectiveAdaptiveSampleStep, effectiveAdaptiveThresholdMargin,
                fluidMaxY, matterByY, cellKernel));

        if (cellKernel) {
            if (classified == null) {
                fillCellLattice(scratch, x0, z0, minY, passMaxY);
            }
            return emitCellPass(chunk, scratch, classified, x0, z0, minY, passMaxY, minSection, maxSection,
                    activeColumnIndices, activeColumnTopY, activeColumnCount, surfaceFluidBoundaries,
                    surfaceBreakThresholdBoost, verticalEdgeFade, fluidMaxY, matterByY, fluidSupportPlan);
        }

        for (int sectionIndex = minSection; sectionIndex <= maxSection; sectionIndex++) {
            int sectionMinY = Math.max(minY, PowerOfTwoCoordinates.chunkToBlock(sectionIndex));
            int sectionMaxY = Math.min(passMaxY, PowerOfTwoCoordinates.chunkToBlock(sectionIndex) + 15);
            MatterSlice<MatterCavern> cavernSlice = resolveCavernSlice(scratch, chunk, sectionIndex);

            for (int y = sectionMinY; y <= sectionMaxY; y++) {
                int planeCount = 0;
                for (int activeIndex = 0; activeIndex < activeColumnCount; activeIndex++) {
                    if (activeColumnTopY[activeIndex] < y) {
                        continue;
                    }

                    int columnIndex = activeColumnIndices[activeIndex];
                    if (SurfaceFluidBoundaryPlan.protects(surfaceFluidBoundaries, columnIndex, y)) {
                        continue;
                    }
                    planeColumnIndices[planeCount] = columnIndex;
                    double localThreshold = passThreshold[columnIndex];
                    if (surfaceBreakColumn[columnIndex] && y >= surfaceBreakFloorY[columnIndex]) {
                        localThreshold += surfaceBreakThresholdBoost;
                    }
                    localThreshold -= verticalEdgeFade[y - minY];
                    localThreshold = applyBoundaryFade(scratch, localThreshold, columnIndex, y, minY);
                    planeThresholdLimit[planeCount] = localThreshold * normalizationFactor;
                    planeCount++;
                }

                if (planeCount == 0) {
                    continue;
                }

                if (classified == null) {
                    classifyDensityPlaneAdaptive(
                            scratch,
                            x0,
                            z0,
                            y,
                            planeColumnIndices,
                            planeThresholdLimit,
                            planeCount,
                            planeCarve,
                            effectiveAdaptiveSampleStep,
                            effectiveAdaptiveThresholdMargin
                    );
                } else {
                    copyClassifiedPlane(classified, y - minY, planeColumnIndices, planeCount, planeCarve);
                }
                int fadeIndex = y - minY;
                int localY = y & 15;
                MatterCavern verticalMatter = matterByY[fadeIndex];

                if (skipExistingCarved) {
                    for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
                        if (!planeCarve[planeIndex]) {
                            continue;
                        }

                        int columnIndex = planeColumnIndices[planeIndex];
                        int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
                        int localZ = columnIndex & 15;
                        if (cavernSlice.get(localX, localY, localZ) != null) {
                            continue;
                        }

                        double localThreshold = planeThresholdLimit[planeIndex] * inverseNormalization;
                        MatterCavern matter = resolveMatter(scratch, verticalMatter, x0 + localX, y, z0 + localZ,
                                columnIndex, fluidMaxY, localThreshold);
                        writeCavern(cavernSlice, localX, y, localZ, matter, fluidSupportPlan);
                        carved++;
                    }
                    continue;
                }

                for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
                    if (!planeCarve[planeIndex]) {
                        continue;
                    }

                    int columnIndex = planeColumnIndices[planeIndex];
                    int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
                    int localZ = columnIndex & 15;
                    double localThreshold = planeThresholdLimit[planeIndex] * inverseNormalization;
                    MatterCavern matter = classified == null
                            ? resolveMatter(scratch, verticalMatter, x0 + localX, y, z0 + localZ,
                                    columnIndex, fluidMaxY, localThreshold)
                            : (classified[fadeIndex * 256 + columnIndex] & DENSITY_FLUID) != 0
                                    ? carveFluid : verticalMatter;
                    writeCavern(cavernSlice, localX, y, localZ, matter, fluidSupportPlan);
                    carved++;
                }
            }
        }

        return carved;
    }

    private double resolveAdaptivePlaneThresholdMargin(
            double adaptiveThresholdMargin,
            int adaptiveSampleStep,
            int effectiveAdaptiveSampleStep
    ) {
        if (effectiveAdaptiveSampleStep <= adaptiveSampleStep) {
            return adaptiveThresholdMargin;
        }

        return adaptiveThresholdMargin + ((effectiveAdaptiveSampleStep - adaptiveSampleStep) * ADAPTIVE_DEEP_MARGIN_BOOST);
    }

    private boolean usesCellKernel(int effectiveAdaptiveSampleStep) {
        return effectiveAdaptiveSampleStep == ADAPTIVE_DEEP_SAMPLE_STEP
                && verticalDensityStep == 1
                && parallelDensity
                && (hasWarp || !hasModules);
    }

    private void prepareCellPlan(
            CaveCarveScratch plan,
            int x0,
            int z0,
            int minY,
            int passMaxY,
            int[] activeColumnIndices,
            int activeColumnCount,
            long[] surfaceFluidBoundaries,
            double surfaceBreakThresholdBoost
    ) {
        int rows = passMaxY - minY + 1;
        if (plan.rowActiveCount.length < rows + 1) {
            plan.rowActiveCount = new int[rows + 1];
        }
        int[] rowActiveCount = plan.rowActiveCount;
        Arrays.fill(rowActiveCount, 0, rows + 1, 0);
        Arrays.fill(plan.cellPassBits, 0L);
        Arrays.fill(plan.cellThresholdMin, Double.POSITIVE_INFINITY);
        Arrays.fill(plan.cellThresholdMax, Double.NEGATIVE_INFINITY);
        Arrays.fill(plan.cellThresholdMaxBoost, Double.NEGATIVE_INFINITY);
        Arrays.fill(plan.cellBreakFloorMin, Integer.MAX_VALUE);
        Arrays.fill(plan.cellCeilingFadeStart, Integer.MAX_VALUE);
        Arrays.fill(plan.cellTopY, Integer.MIN_VALUE);
        Arrays.fill(plan.cellMinTopY, Integer.MAX_VALUE);
        Arrays.fill(plan.cellProtected, false);
        prepareAdaptiveGeometry(plan, ADAPTIVE_DEEP_SAMPLE_STEP, 2, 3);
        double[] passThreshold = plan.passThreshold;
        for (int activeIndex = 0; activeIndex < activeColumnCount; activeIndex++) {
            int column = activeColumnIndices[activeIndex];
            int cell = ((column >> 7) << 1) | ((column >> 3) & 1);
            int top = plan.columnMaxY[column];
            // A cell may skip per-block checks only if every wall displacement gives the same result.
            double relief = plan.wallRelief[column];
            double threshold = passThreshold[column] + relief;
            plan.cellPassBits[column >> 6] |= 1L << column;
            plan.cellThresholdMin[cell] = Math.min(plan.cellThresholdMin[cell], passThreshold[column] - relief);
            plan.cellThresholdMax[cell] = Math.max(plan.cellThresholdMax[cell], threshold);
            if (plan.surfaceBreakColumn[column]) {
                plan.cellThresholdMaxBoost[cell] = Math.max(plan.cellThresholdMaxBoost[cell], threshold + surfaceBreakThresholdBoost);
                plan.cellBreakFloorMin[cell] = Math.min(plan.cellBreakFloorMin[cell], plan.surfaceBreakFloorY[column]);
            } else {
                plan.cellThresholdMaxBoost[cell] = Math.max(plan.cellThresholdMaxBoost[cell], threshold);
            }
            if (relief > 0D) plan.cellProtected[cell] = true;
            if (plan.surfaceCeilingColumn[column]) {
                plan.cellCeilingFadeStart[cell] = Math.min(plan.cellCeilingFadeStart[cell], top - SURFACE_CEILING_FADE_DEPTH + 1);
            }
            plan.cellTopY[cell] = Math.max(plan.cellTopY[cell], top);
            plan.cellMinTopY[cell] = Math.min(plan.cellMinTopY[cell], top);
            int protectStart = SurfaceFluidBoundaryPlan.NO_BOUNDARY;
            int protectEnd = Integer.MIN_VALUE;
            if (surfaceFluidBoundaries != null) {
                long boundary = surfaceFluidBoundaries[column];
                protectStart = SurfaceFluidBoundaryPlan.startY(boundary);
                protectEnd = SurfaceFluidBoundaryPlan.endY(boundary);
            }
            plan.columnProtectStartY[column] = protectStart;
            plan.columnProtectEndY[column] = protectEnd;
            rowActiveCount[0]++;
            rowActiveCount[top - minY + 1]--;
            int protectedFrom = Math.max(protectStart, minY);
            int protectedTo = Math.min(protectEnd, top);
            if (protectedFrom <= protectedTo) {
                rowActiveCount[protectedFrom - minY]--;
                rowActiveCount[protectedTo - minY + 1]++;
                plan.cellProtected[cell] = true;
            }
        }
        for (int row = 1; row < rows; row++) {
            rowActiveCount[row] += rowActiveCount[row - 1];
        }
        int usedCorners = 0;
        for (int cell = 0; cell < 4; cell++) {
            if (plan.cellTopY[cell] >= minY) {
                usedCorners |= CELL_CORNER_MASKS[cell];
            }
        }
        prepareCellLattice(plan, x0 >> CaveDensityGrid.LATTICE_SHIFT, z0 >> CaveDensityGrid.LATTICE_SHIFT, minY, passMaxY,
                usedCorners);
    }

    private void prepareCellLattice(CaveCarveScratch plan, int latticeX, int latticeZ, int minY, int passMaxY, int usedCorners) {
        CaveDensityLattice lattice = plan.cellLattice;
        lattice.reset(minY, passMaxY - minY + 1);
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            boolean used = (usedCorners & (1 << corner)) != 0;
            int cornerX = latticeX + (corner / 3);
            int cornerZ = latticeZ + (corner % 3);
            lattice.densityColumns[corner] = used ? densityGrid.column(densityOwner, densityMaximumY + 1, cornerX, cornerZ) : null;
            lattice.warpColumns[corner] = used && hasWarp
                    ? densityGrid.warpColumn(warpOwner, densityMaximumY + 2, cornerX, cornerZ) : null;
        }
        for (int y = minY; y <= passMaxY; y++) {
            if (plan.rowActiveCount[y - minY] < ADAPTIVE_MIN_PLANE_COLUMNS) {
                continue;
            }
            int cells = 0;
            int corners = 0;
            for (int cell = 0; cell < 4; cell++) {
                if (isCellActive(plan, cell, y)) {
                    cells |= 1 << cell;
                    corners |= CELL_CORNER_MASKS[cell];
                }
            }
            lattice.markRow(y, cells, corners);
        }
    }

    private void fillCellLattice(CaveCarveScratch plan, int x0, int z0, int fromY, int toY) {
        CaveLatticeBatch batch = CaveLatticeBatch.acquire();
        try {
            fillCellLattice(batch, plan.cellLattice, x0, z0, fromY, toY);
        } finally {
            batch.release();
        }
    }

    private void fillCellLattice(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0, int fromY, int toY) {
        batch.ensure((toY - fromY + 1) * CaveDensityLattice.CORNERS);
        int[] latticeY = batch.y;
        int[] cornerStart = batch.cornerStart;
        long reads = 0L;
        int count = 0;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            cornerStart[corner] = count;
            CaveDensityGrid.Column column = lattice.densityColumns[corner];
            for (int y = fromY; y <= toY; y++) {
                if (!lattice.needs(corner, y)) {
                    continue;
                }
                reads++;
                double cached = column == null ? Double.NaN : column.get(y);
                if (Double.isNaN(cached)) {
                    latticeY[count++] = y;
                } else {
                    lattice.store(corner, y, cached);
                }
            }
        }
        cornerStart[CaveDensityLattice.CORNERS] = count;
        densityGrid.densityMeter().hits(reads - count);
        if (count > 0) {
            long started = System.nanoTime();
            sampleLatticePoints(batch, lattice, x0, z0, count);
            densityGrid.densityMeter().misses(count, System.nanoTime() - started);
            double[] density = batch.density;
            for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
                CaveDensityGrid.Column column = lattice.densityColumns[corner];
                for (int index = cornerStart[corner]; index < cornerStart[corner + 1]; index++) {
                    lattice.store(corner, latticeY[index], density[index]);
                    if (column != null) {
                        column.set(latticeY[index], density[index]);
                    }
                }
            }
        }
        if (GenerationCounter.ENABLED) {
            GenerationCounter.CAVE_LATTICE_READS.add(reads);
            GenerationCounter.CAVE_LATTICE_SAMPLES.add(count);
        }
    }

    private void sampleLatticePoints(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0, int count) {
        double[] xs = batch.warpedX;
        double[] ys = batch.warpedY;
        double[] zs = batch.warpedZ;
        if (hasWarp) {
            resolveLatticeWarp(batch, lattice, x0, z0);
        } else {
            int[] latticeY = batch.y;
            int[] cornerStart = batch.cornerStart;
            for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
                double x = x0 + (corner / 3) * ADAPTIVE_DEEP_SAMPLE_STEP;
                double z = z0 + (corner % 3) * ADAPTIVE_DEEP_SAMPLE_STEP;
                for (int index = cornerStart[corner]; index < cornerStart[corner + 1]; index++) {
                    xs[index] = x;
                    ys[index] = latticeY[index];
                    zs[index] = z;
                }
            }
        }
        NoiseScratch noise = batch.noise;
        double[] density = batch.density;
        double[] values = batch.values;
        baseDensity.fillPoints3D(noise, xs, ys, zs, count, values);
        for (int index = 0; index < count; index++) {
            density[index] = values[index] * baseWeight;
        }
        detailDensity.fillPoints3D(noise, xs, ys, zs, count, values);
        for (int index = 0; index < count; index++) {
            density[index] += values[index] * detailWeight;
        }
        if (hasWarp) {
            for (CaveFieldModuleState module : modules) {
                addLatticeModule(batch, module, count);
            }
        }
        for (int index = 0; index < count; index++) {
            density[index] = density[index] * inverseNormalization;
        }
    }

    private void addLatticeModule(CaveLatticeBatch batch, CaveFieldModuleState module, int count) {
        NoiseScratch noise = batch.noise;
        int[] latticeY = batch.y;
        double[] xs = batch.warpedX;
        double[] ys = batch.warpedY;
        double[] zs = batch.warpedZ;
        double[] density = batch.density;
        double[] values = batch.values;
        int[] band = batch.pointIndex;
        int inBand = 0;
        for (int index = 0; index < count; index++) {
            int y = latticeY[index];
            if (y >= module.minY && y <= module.maxY) {
                band[inBand++] = index;
            }
        }
        if (inBand == 0) {
            return;
        }
        if (inBand == count) {
            module.density.fillPoints3D(noise, xs, ys, zs, count, values);
            for (int index = 0; index < count; index++) {
                double moduleDensity = values[index] - module.threshold;
                if (module.invert) {
                    moduleDensity = -moduleDensity;
                }
                density[index] += moduleDensity * module.weight;
            }
            return;
        }
        double[] bandX = batch.pointX;
        double[] bandY = batch.pointY;
        double[] bandZ = batch.pointZ;
        for (int slot = 0; slot < inBand; slot++) {
            int index = band[slot];
            bandX[slot] = xs[index];
            bandY[slot] = ys[index];
            bandZ[slot] = zs[index];
        }
        module.density.fillPoints3D(noise, bandX, bandY, bandZ, inBand, values);
        for (int slot = 0; slot < inBand; slot++) {
            double moduleDensity = values[slot] - module.threshold;
            if (module.invert) {
                moduleDensity = -moduleDensity;
            }
            density[band[slot]] += moduleDensity * module.weight;
        }
    }

    private void resolveLatticeWarp(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0) {
        int[] latticeY = batch.y;
        int[] cornerStart = batch.cornerStart;
        int[] snapStart = batch.snapStart;
        int[] snapY = batch.snapY;
        boolean[] snapMissing = batch.snapMissing;
        double[] warpA = batch.warpA;
        double[] warpB = batch.warpB;
        int snapCount = 0;
        int pending = 0;
        long computed = 0L;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            int first = snapCount;
            snapStart[corner] = first;
            for (int index = cornerStart[corner]; index < cornerStart[corner + 1]; index++) {
                int snap = snapWarp(latticeY[index]);
                if (snapCount == first || snapY[snapCount - 1] != snap) {
                    snapY[snapCount++] = snap;
                }
            }
            if (snapCount == first) {
                continue;
            }
            int x = x0 + (corner / 3) * ADAPTIVE_DEEP_SAMPLE_STEP;
            int z = z0 + (corner % 3) * ADAPTIVE_DEEP_SAMPLE_STEP;
            CaveDensityGrid.Column warpColumn = lattice.warpColumns[corner];
            int runStart = -1;
            for (int snapIndex = first; snapIndex <= snapCount; snapIndex++) {
                boolean missing = false;
                if (snapIndex < snapCount) {
                    int snap = snapY[snapIndex];
                    double cachedA = warpColumn == null ? Double.NaN : warpColumn.get(snap);
                    double cachedB = warpColumn == null ? Double.NaN : warpColumn.get(snap + 1);
                    missing = Double.isNaN(cachedA) || Double.isNaN(cachedB);
                    snapMissing[snapIndex] = missing;
                    warpA[snapIndex] = cachedA;
                    warpB[snapIndex] = cachedB;
                }
                if (runStart >= 0 && (!missing || snapY[snapIndex] != snapY[snapIndex - 1] + warpResolution)) {
                    pending = queueLatticeWarpRun(batch, x, z, runStart, snapIndex, pending);
                    computed += snapIndex - runStart;
                    runStart = -1;
                }
                if (missing && runStart < 0) {
                    runStart = snapIndex;
                }
            }
        }
        snapStart[CaveDensityLattice.CORNERS] = snapCount;
        densityGrid.warpMeter().hits(snapCount - computed);
        if (pending > 0) {
            long started = System.nanoTime();
            evaluateLatticeWarpPoints(batch, lattice, pending);
            densityGrid.warpMeter().misses(computed, System.nanoTime() - started);
        }
        if (GenerationCounter.ENABLED) {
            GenerationCounter.CAVE_WARP_SAMPLES.add(computed);
        }
        double[] warpedX = batch.warpedX;
        double[] warpedY = batch.warpedY;
        double[] warpedZ = batch.warpedZ;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            int x = x0 + (corner / 3) * ADAPTIVE_DEEP_SAMPLE_STEP;
            int z = z0 + (corner % 3) * ADAPTIVE_DEEP_SAMPLE_STEP;
            int snapIndex = snapStart[corner];
            for (int index = cornerStart[corner]; index < cornerStart[corner + 1]; index++) {
                int y = latticeY[index];
                int snap = snapWarp(y);
                while (snapY[snapIndex] != snap) {
                    snapIndex++;
                }
                double a = warpA[snapIndex];
                double b = warpB[snapIndex];
                warpedX[index] = x + (a * warpStrength);
                warpedY[index] = y + (b * warpStrength);
                warpedZ[index] = z + ((a - b) * 0.5D * warpStrength);
            }
        }
    }

    private int queueLatticeWarpRun(CaveLatticeBatch batch, int x, int z, int from, int to, int pending) {
        int[] snapY = batch.snapY;
        double[] pointX = batch.pointX;
        double[] pointY = batch.pointY;
        double[] pointZ = batch.pointZ;
        int[] target = batch.pointIndex;
        int length = to - from;
        int queued = pending;
        if (length == 1) {
            pointX[queued] = x;
            pointY[queued] = snapY[from];
            pointZ[queued] = z;
            target[queued++] = from << 1;
        } else {
            double[] column = batch.values;
            warpDensity.fillColumn3D(batch.noise, x, z, snapY[from], warpResolution, length, column);
            System.arraycopy(column, 0, batch.warpA, from, length);
        }
        for (int snapIndex = from; snapIndex < to; snapIndex++) {
            pointX[queued] = x + WARP_B_OFFSET_X;
            pointY[queued] = snapY[snapIndex] - WARP_B_OFFSET_Y;
            pointZ[queued] = z + WARP_B_OFFSET_Z;
            target[queued++] = (snapIndex << 1) | 1;
        }
        return queued;
    }

    private void evaluateLatticeWarpPoints(CaveLatticeBatch batch, CaveDensityLattice lattice, int pending) {
        double[] values = batch.values;
        warpDensity.fillPoints3D(batch.noise, batch.pointX, batch.pointY, batch.pointZ, pending, values);
        int[] target = batch.pointIndex;
        double[] warpA = batch.warpA;
        double[] warpB = batch.warpB;
        for (int slot = 0; slot < pending; slot++) {
            int code = target[slot];
            if ((code & 1) == 0) {
                warpA[code >> 1] = values[slot];
            } else {
                warpB[code >> 1] = values[slot];
            }
        }
        int[] snapStart = batch.snapStart;
        int[] snapY = batch.snapY;
        boolean[] snapMissing = batch.snapMissing;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            CaveDensityGrid.Column warpColumn = lattice.warpColumns[corner];
            if (warpColumn == null) {
                continue;
            }
            for (int snapIndex = snapStart[corner]; snapIndex < snapStart[corner + 1]; snapIndex++) {
                if (snapMissing[snapIndex]) {
                    warpColumn.set(snapY[snapIndex], warpA[snapIndex]);
                    warpColumn.set(snapY[snapIndex] + 1, warpB[snapIndex]);
                }
            }
        }
    }

    private int emitCellPass(
            MantleChunk<Matter> chunk,
            CaveCarveScratch scratch,
            byte[] classified,
            int x0,
            int z0,
            int minY,
            int passMaxY,
            int minSection,
            int maxSection,
            int[] activeColumnIndices,
            int[] activeColumnTopY,
            int activeColumnCount,
            long[] surfaceFluidBoundaries,
            double surfaceBreakThresholdBoost,
            double[] verticalEdgeFade,
            int[] fluidMaxY,
            MatterCavern[] matterByY,
            CaveFluidSupportPlan fluidSupportPlan
    ) {
        int carved = 0;
        long[] rowBits = scratch.rowCarveBits;
        for (int sectionIndex = minSection; sectionIndex <= maxSection; sectionIndex++) {
            int sectionMinY = Math.max(minY, PowerOfTwoCoordinates.chunkToBlock(sectionIndex));
            int sectionMaxY = Math.min(passMaxY, PowerOfTwoCoordinates.chunkToBlock(sectionIndex) + 15);
            MatterSlice<MatterCavern> cavernSlice = resolveCavernSlice(scratch, chunk, sectionIndex);
            for (int y = sectionMinY; y <= sectionMaxY; y++) {
                int fadeIndex = y - minY;
                if (scratch.rowActiveCount[fadeIndex] == 0) {
                    continue;
                }
                MatterCavern verticalMatter = matterByY[fadeIndex];
                if (classified != null) {
                    carved += emitClassifiedRow(cavernSlice, classified, fadeIndex, y, verticalMatter, fluidSupportPlan);
                    continue;
                }
                classifyAdaptiveRow(scratch, scratch, x0, z0, y, minY, activeColumnIndices, activeColumnTopY,
                        activeColumnCount, surfaceFluidBoundaries, surfaceBreakThresholdBoost, verticalEdgeFade, rowBits);
                for (int word = 0; word < 4; word++) {
                    long bits = rowBits[word];
                    while (bits != 0L) {
                        int column = (word << 6) | Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        int localX = PowerOfTwoCoordinates.unpackLocal16X(column);
                        int localZ = column & 15;
                        MatterCavern matter = verticalMatter;
                        if (verticalMatter != carveLava && y <= fluidMaxY[column]) {
                            matter = resolveMatter(scratch, verticalMatter, x0 + localX, y, z0 + localZ, column, fluidMaxY,
                                    cellThreshold(scratch, column, y, minY, surfaceBreakThresholdBoost, verticalEdgeFade));
                        }
                        writeCavern(cavernSlice, localX, y, localZ, matter, fluidSupportPlan);
                        carved++;
                    }
                }
            }
        }
        flushCellCounters(scratch);
        return carved;
    }

    private int emitClassifiedRow(MatterSlice<MatterCavern> cavernSlice, byte[] classified, int fadeIndex, int y,
                                  MatterCavern verticalMatter, CaveFluidSupportPlan fluidSupportPlan) {
        int carved = 0;
        int offset = fadeIndex * 256;
        for (int column = 0; column < 256; column++) {
            byte flags = classified[offset + column];
            if ((flags & DENSITY_CARVE) == 0) {
                continue;
            }
            MatterCavern matter = (flags & DENSITY_FLUID) != 0 ? carveFluid : verticalMatter;
            writeCavern(cavernSlice, PowerOfTwoCoordinates.unpackLocal16X(column), y, column & 15, matter, fluidSupportPlan);
            carved++;
        }
        return carved;
    }

    private void classifyCellRows(DensityPass pass, int minimumY, int maximumY, byte[] classified) {
        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        try {
            classifyCellRows(scratch, pass, minimumY, maximumY, classified);
        } finally {
            scratch.release();
        }
    }

    private void classifyCellRows(CaveCarveScratch scratch, DensityPass pass, int minimumY, int maximumY,
                                  byte[] classified) {
        CaveCarveScratch plan = pass.sourceScratch();
        fillCellLattice(plan, pass.x(), pass.z(), minimumY, maximumY);
        long[] rowBits = scratch.rowCarveBits;
        for (int y = minimumY; y <= maximumY; y++) {
            int fadeIndex = y - pass.minimumY();
            if (plan.rowActiveCount[fadeIndex] == 0) {
                continue;
            }
            classifyAdaptiveRow(scratch, plan, pass.x(), pass.z(), y, pass.minimumY(), pass.columns(), pass.columnTops(),
                    pass.columnCount(), pass.fluidBoundaries(), pass.surfaceBreakBoost(), pass.verticalFade(), rowBits);
            MatterCavern verticalMatter = pass.matterByY()[fadeIndex];
            int offset = fadeIndex * 256;
            for (int word = 0; word < 4; word++) {
                long bits = rowBits[word];
                while (bits != 0L) {
                    int column = (word << 6) | Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    MatterCavern matter = verticalMatter;
                    if (verticalMatter != carveLava && y <= pass.fluidTops()[column]) {
                        matter = resolveMatter(scratch, verticalMatter, pass.x() + PowerOfTwoCoordinates.unpackLocal16X(column),
                                y, pass.z() + (column & 15), column, pass.fluidTops(),
                                cellThreshold(plan, column, y, pass.minimumY(), pass.surfaceBreakBoost(), pass.verticalFade()));
                    }
                    classified[offset + column] = matter == carveFluid ? DENSITY_CARVE | DENSITY_FLUID : DENSITY_CARVE;
                }
            }
        }
        flushCellCounters(scratch);
    }

    private void classifyAdaptiveRow(
            CaveCarveScratch scratch,
            CaveCarveScratch plan,
            int x0,
            int z0,
            int y,
            int minY,
            int[] activeColumnIndices,
            int[] activeColumnTopY,
            int activeColumnCount,
            long[] surfaceFluidBoundaries,
            double surfaceBreakThresholdBoost,
            double[] verticalEdgeFade,
            long[] rowBits
    ) {
        Arrays.fill(rowBits, 0L);
        if (plan.rowActiveCount[y - minY] >= ADAPTIVE_MIN_PLANE_COLUMNS) {
            classifyCellRow(scratch, plan, y, minY, surfaceBreakThresholdBoost, verticalEdgeFade, rowBits);
            return;
        }
        int[] planeColumnIndices = scratch.planeColumnIndices;
        double[] planeThresholdLimit = scratch.planeThresholdLimit;
        boolean[] planeCarve = scratch.planeCarve;
        int planeCount = 0;
        for (int activeIndex = 0; activeIndex < activeColumnCount; activeIndex++) {
            if (activeColumnTopY[activeIndex] < y) {
                continue;
            }
            int columnIndex = activeColumnIndices[activeIndex];
            if (SurfaceFluidBoundaryPlan.protects(surfaceFluidBoundaries, columnIndex, y)) {
                continue;
            }
            planeColumnIndices[planeCount] = columnIndex;
            planeThresholdLimit[planeCount] = cellLocalThreshold(plan, columnIndex, y, minY, surfaceBreakThresholdBoost,
                    verticalEdgeFade) * normalizationFactor;
            planeCount++;
        }
        classifyDensityPlane(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            if (planeCarve[planeIndex]) {
                int columnIndex = planeColumnIndices[planeIndex];
                rowBits[columnIndex >> 6] |= 1L << columnIndex;
            }
        }
        scratch.exactRows++;
    }

    private void classifyCellRow(
            CaveCarveScratch scratch,
            CaveCarveScratch plan,
            int y,
            int minY,
            double surfaceBreakThresholdBoost,
            double[] verticalEdgeFade,
            long[] rowBits
    ) {
        CaveDensityLattice lattice = plan.cellLattice;
        int activeCells = lattice.cells(y);
        if (activeCells == 0) {
            return;
        }
        int fadeIndex = y - minY;
        double fade = verticalEdgeFade[fadeIndex];
        double closure = plan.surfaceClosureThreshold[fadeIndex];
        boolean nearWater = plan.corridor.closesAt(y);
        for (int cell = 0; cell < 4; cell++) {
            if ((activeCells & (1 << cell)) == 0) {
                continue;
            }
            int corner = ((cell >> 1) * 3) + (cell & 1);
            double d00 = lattice.density(corner, y);
            double d01 = lattice.density(corner + 1, y);
            double d10 = lattice.density(corner + 3, y);
            double d11 = lattice.density(corner + 4, y);
            double low = plan.cellThresholdMin[cell] - fade;
            if (y >= plan.cellCeilingFadeStart[cell]) {
                low = Math.min(low, closure);
            }
            if (nearWater) {
                low = Double.NEGATIVE_INFINITY;
            }
            double high = (y >= plan.cellBreakFloorMin[cell] ? plan.cellThresholdMaxBoost[cell] : plan.cellThresholdMax[cell]) - fade;
            int decision = CaveCellKernel.decide(d00, d01, d10, d11,
                    CaveCellKernel.threshold(low, normalizationFactor, inverseNormalization),
                    CaveCellKernel.threshold(high, normalizationFactor, inverseNormalization));
            boolean uniform = !nearWater && !plan.cellProtected[cell] && y <= plan.cellMinTopY[cell];
            if (decision == CaveCellKernel.NONE) {
                scratch.solidCells++;
            } else if (decision == CaveCellKernel.ALL) {
                scratch.openCells++;
                if (uniform) {
                    int word = (cell >> 1) << 1;
                    long mask = CELL_Z_MASKS[cell & 1];
                    rowBits[word] |= plan.cellPassBits[word] & mask;
                    rowBits[word + 1] |= plan.cellPassBits[word + 1] & mask;
                } else {
                    markActiveCellColumns(plan, cell, y, rowBits);
                }
            } else {
                scratch.mixedCells++;
                if (uniform && y < plan.cellCeilingFadeStart[cell] && y < plan.cellBreakFloorMin[cell]) {
                    classifyPlainMixedCell(plan, cell, fade, d00, d01, d10, d11, rowBits);
                } else {
                    classifyMixedCell(plan, cell, y, minY, surfaceBreakThresholdBoost, verticalEdgeFade, d00, d01, d10, d11, rowBits);
                }
            }
        }
    }

    private void classifyMixedCell(
            CaveCarveScratch plan,
            int cell,
            int y,
            int minY,
            double surfaceBreakThresholdBoost,
            double[] verticalEdgeFade,
            double d00,
            double d01,
            double d10,
            double d11,
            long[] rowBits
    ) {
        double[] adaptiveTx = plan.adaptiveTx;
        double[] adaptiveTz = plan.adaptiveTz;
        int firstLocalX = (cell >> 1) << 3;
        int firstLocalZ = (cell & 1) << 3;
        for (int localX = firstLocalX; localX < firstLocalX + ADAPTIVE_DEEP_SAMPLE_STEP; localX++) {
            int rowColumn = PowerOfTwoCoordinates.packLocal16(localX, firstLocalZ);
            double tx = adaptiveTx[rowColumn];
            double dx0 = d00 + ((d10 - d00) * tx);
            double dx1 = d01 + ((d11 - d01) * tx);
            double slope = dx1 - dx0;
            for (int column = rowColumn; column < rowColumn + ADAPTIVE_DEEP_SAMPLE_STEP; column++) {
                if (!isCellColumnActive(plan, column, y)) {
                    continue;
                }
                double predictedDensity = dx0 + (slope * adaptiveTz[column]);
                if (predictedDensity <= cellThreshold(plan, column, y, minY, surfaceBreakThresholdBoost, verticalEdgeFade)) {
                    rowBits[column >> 6] |= 1L << column;
                }
            }
        }
    }

    private void classifyPlainMixedCell(
            CaveCarveScratch plan,
            int cell,
            double fade,
            double d00,
            double d01,
            double d10,
            double d11,
            long[] rowBits
    ) {
        double[] passThreshold = plan.passThreshold;
        double[] adaptiveTx = plan.adaptiveTx;
        double[] adaptiveTz = plan.adaptiveTz;
        int firstLocalX = (cell >> 1) << 3;
        int firstLocalZ = (cell & 1) << 3;
        for (int localX = firstLocalX; localX < firstLocalX + ADAPTIVE_DEEP_SAMPLE_STEP; localX++) {
            int rowColumn = PowerOfTwoCoordinates.packLocal16(localX, firstLocalZ);
            double tx = adaptiveTx[rowColumn];
            double dx0 = d00 + ((d10 - d00) * tx);
            double dx1 = d01 + ((d11 - d01) * tx);
            double slope = dx1 - dx0;
            long bits = 0L;
            for (int offset = 0; offset < ADAPTIVE_DEEP_SAMPLE_STEP; offset++) {
                int column = rowColumn + offset;
                double predictedDensity = dx0 + (slope * adaptiveTz[column]);
                if (predictedDensity <= CaveCellKernel.threshold(passThreshold[column] - fade, normalizationFactor,
                        inverseNormalization)) {
                    bits |= 1L << offset;
                }
            }
            rowBits[rowColumn >> 6] |= bits << (rowColumn & 63);
        }
    }

    private static void markActiveCellColumns(CaveCarveScratch plan, int cell, int y, long[] rowBits) {
        int firstLocalX = (cell >> 1) << 3;
        int firstLocalZ = (cell & 1) << 3;
        for (int localX = firstLocalX; localX < firstLocalX + ADAPTIVE_DEEP_SAMPLE_STEP; localX++) {
            int rowColumn = PowerOfTwoCoordinates.packLocal16(localX, firstLocalZ);
            for (int column = rowColumn; column < rowColumn + ADAPTIVE_DEEP_SAMPLE_STEP; column++) {
                if (isCellColumnActive(plan, column, y)) {
                    rowBits[column >> 6] |= 1L << column;
                }
            }
        }
    }

    private static boolean isCellActive(CaveCarveScratch plan, int cell, int y) {
        if (y > plan.cellTopY[cell]) {
            return false;
        }
        if (!plan.cellProtected[cell]) {
            return true;
        }
        int firstLocalX = (cell >> 1) << 3;
        int firstLocalZ = (cell & 1) << 3;
        for (int localX = firstLocalX; localX < firstLocalX + ADAPTIVE_DEEP_SAMPLE_STEP; localX++) {
            int rowColumn = PowerOfTwoCoordinates.packLocal16(localX, firstLocalZ);
            for (int column = rowColumn; column < rowColumn + ADAPTIVE_DEEP_SAMPLE_STEP; column++) {
                if (isCellColumnActive(plan, column, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isCellColumnActive(CaveCarveScratch plan, int column, int y) {
        return (plan.cellPassBits[column >> 6] & (1L << column)) != 0L
                && plan.columnMaxY[column] >= y
                && (y < plan.columnProtectStartY[column] || y > plan.columnProtectEndY[column]);
    }

    private double cellThreshold(CaveCarveScratch plan, int column, int y, int minY, double surfaceBreakThresholdBoost,
                                 double[] verticalEdgeFade) {
        return CaveCellKernel.threshold(cellLocalThreshold(plan, column, y, minY, surfaceBreakThresholdBoost, verticalEdgeFade),
                normalizationFactor, inverseNormalization);
    }

    private double cellLocalThreshold(CaveCarveScratch plan, int column, int y, int minY, double surfaceBreakThresholdBoost,
                                      double[] verticalEdgeFade) {
        double localThreshold = plan.passThreshold[column];
        if (plan.surfaceBreakColumn[column] && y >= plan.surfaceBreakFloorY[column]) {
            localThreshold += surfaceBreakThresholdBoost;
        }
        localThreshold -= verticalEdgeFade[y - minY];
        return applyBoundaryFade(plan, localThreshold, column, y, minY);
    }

    private static void flushCellCounters(CaveCarveScratch scratch) {
        if (scratch.solidCells != 0L) {
            SOLID_CELLS.add(scratch.solidCells);
            scratch.solidCells = 0L;
        }
        if (scratch.openCells != 0L) {
            OPEN_CELLS.add(scratch.openCells);
            scratch.openCells = 0L;
        }
        if (scratch.mixedCells != 0L) {
            MIXED_CELLS.add(scratch.mixedCells);
            scratch.mixedCells = 0L;
        }
        if (scratch.exactRows != 0L) {
            EXACT_ROWS.add(scratch.exactRows);
            scratch.exactRows = 0L;
        }
    }

    private int carvePassLattice(
            CaveCarveScratch scratch,
            MantleChunk<Matter> chunk,
            int x0,
            int z0,
            int minY,
            int maxY,
            int latticeStep,
            double surfaceBreakThresholdBoost,
            int[] columnMaxY,
            int[] fluidMaxY,
            long[] surfaceFluidBoundaries,
            int[] surfaceBreakFloorY,
            boolean[] surfaceBreakColumn,
            double[] columnThreshold,
            double[] clampedWeights,
            double[] verticalEdgeFade,
            MatterCavern[] matterByY,
            CaveFluidSupportPlan fluidSupportPlan,
            double minWeight,
            double thresholdPenalty,
            double thresholdBoost,
            boolean skipExistingCarved
    ) {
        int carved = 0;
        double[] passThreshold = scratch.passThreshold;
        int[] tileIndices = scratch.tileIndices;
        int[] tileLocalX = scratch.tileLocalX;
        int[] tileLocalZ = scratch.tileLocalZ;
        int[] tileTopY = scratch.tileTopY;

        for (int index = 0; index < 256; index++) {
            double columnWeight = clampedWeights[index];
            if (columnWeight <= minWeight || columnMaxY[index] < minY) {
                passThreshold[index] = Double.NaN;
                continue;
            }
            passThreshold[index] = columnThreshold[index] + thresholdBoost - ((1D - columnWeight) * thresholdPenalty);
        }

        double[] latticeDensity = sampleLatticeParallel(x0, z0, minY, maxY, latticeStep, passThreshold, columnMaxY);
        int latticeRows = (maxY - minY) / latticeStep + 1;

        for (int lx = 0; lx < 16; lx += 2) {
            int x = x0 + lx;
            int lx1 = lx + 1;
            for (int lz = 0; lz < 16; lz += 2) {
                int z = z0 + lz;
                int lz1 = lz + 1;
                int activeColumns = 0;

                int index00 = PowerOfTwoCoordinates.packLocal16(lx, lz);
                if (!Double.isNaN(passThreshold[index00])) {
                    tileIndices[activeColumns] = index00;
                    tileLocalX[activeColumns] = lx;
                    tileLocalZ[activeColumns] = lz;
                    tileTopY[activeColumns] = columnMaxY[index00];
                    activeColumns++;
                }

                int index01 = PowerOfTwoCoordinates.packLocal16(lx, lz1);
                if (!Double.isNaN(passThreshold[index01])) {
                    tileIndices[activeColumns] = index01;
                    tileLocalX[activeColumns] = lx;
                    tileLocalZ[activeColumns] = lz1;
                    tileTopY[activeColumns] = columnMaxY[index01];
                    activeColumns++;
                }

                int index10 = PowerOfTwoCoordinates.packLocal16(lx1, lz);
                if (!Double.isNaN(passThreshold[index10])) {
                    tileIndices[activeColumns] = index10;
                    tileLocalX[activeColumns] = lx1;
                    tileLocalZ[activeColumns] = lz;
                    tileTopY[activeColumns] = columnMaxY[index10];
                    activeColumns++;
                }

                int index11 = PowerOfTwoCoordinates.packLocal16(lx1, lz1);
                if (!Double.isNaN(passThreshold[index11])) {
                    tileIndices[activeColumns] = index11;
                    tileLocalX[activeColumns] = lx1;
                    tileLocalZ[activeColumns] = lz1;
                    tileTopY[activeColumns] = columnMaxY[index11];
                    activeColumns++;
                }

                if (activeColumns == 0) {
                    continue;
                }

                int tileMaxY = minY;
                for (int columnIndex = 0; columnIndex < activeColumns; columnIndex++) {
                    if (tileTopY[columnIndex] > tileMaxY) {
                        tileMaxY = tileTopY[columnIndex];
                    }
                }
                if (tileMaxY < minY) {
                    continue;
                }

                for (int y = minY; y <= tileMaxY; y += latticeStep) {
                    double density = latticeDensity == null
                            ? sampleDensityOptimized(scratch, x, y, z)
                            : latticeDensity[((lx >> 1) * 8 + (lz >> 1)) * latticeRows + (y - minY) / latticeStep];
                    int stampMaxY = Math.min(maxY, y + 1);
                    for (int yy = y; yy <= stampMaxY; yy++) {
                        MatterCavern verticalMatter = matterByY[yy - minY];
                        MatterSlice<MatterCavern> cavernSlice = resolveCavernSlice(scratch, chunk, PowerOfTwoCoordinates.floorDivPow2(yy, 4));
                        int localY = yy & 15;
                        int fadeIndex = yy - minY;
                        for (int columnIndex = 0; columnIndex < activeColumns; columnIndex++) {
                            if (yy > tileTopY[columnIndex]) {
                                continue;
                            }

                            int index = tileIndices[columnIndex];
                            if (SurfaceFluidBoundaryPlan.protects(surfaceFluidBoundaries, index, yy)) {
                                continue;
                            }
                            double localThreshold = passThreshold[index];
                            if (surfaceBreakColumn[index] && yy >= surfaceBreakFloorY[index]) {
                                localThreshold += surfaceBreakThresholdBoost;
                            }
                            localThreshold -= verticalEdgeFade[fadeIndex];
                            localThreshold = applyBoundaryFade(scratch, localThreshold, index, yy, minY);
                            if (density > localThreshold) {
                                continue;
                            }

                            int localX = tileLocalX[columnIndex];
                            int localZ = tileLocalZ[columnIndex];
                            int worldX = x0 + localX;
                            int worldZ = z0 + localZ;
                            MatterCavern matter = resolveMatter(scratch, verticalMatter, worldX, yy, worldZ,
                                    index, fluidMaxY, localThreshold);
                            if (skipExistingCarved) {
                                if (cavernSlice.get(localX, localY, localZ) == null) {
                                    writeCavern(cavernSlice, localX, yy, localZ, matter, fluidSupportPlan);
                                    carved++;
                                }
                                continue;
                            }

                            writeCavern(cavernSlice, localX, yy, localZ, matter, fluidSupportPlan);
                            carved++;
                        }
                    }
                }
            }
        }

        return carved;
    }

    private int carvePassFallback(
            CaveCarveScratch scratch,
            MantleChunk<Matter> chunk,
            int x0,
            int z0,
            int minY,
            int maxY,
            int sampleStep,
            double surfaceBreakThresholdBoost,
            int[] columnMaxY,
            int[] fluidMaxY,
            long[] surfaceFluidBoundaries,
            int[] surfaceBreakFloorY,
            boolean[] surfaceBreakColumn,
            double[] columnThreshold,
            double[] clampedWeights,
            double[] verticalEdgeFade,
            MatterCavern[] matterByY,
            CaveFluidSupportPlan fluidSupportPlan,
            double minWeight,
            double thresholdPenalty,
            double thresholdBoost,
            boolean skipExistingCarved
    ) {
        int carved = 0;

        for (int lx = 0; lx < 16; lx++) {
            int x = x0 + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = z0 + lz;
                int index = PowerOfTwoCoordinates.packLocal16(lx, lz);
                double columnWeight = clampedWeights[index];
                if (columnWeight <= minWeight) {
                    continue;
                }

                int columnTopY = columnMaxY[index];
                if (columnTopY < minY) {
                    continue;
                }

                boolean breakColumn = surfaceBreakColumn[index];
                int breakFloorY = surfaceBreakFloorY[index];
                double threshold = columnThreshold[index] + thresholdBoost - ((1D - columnWeight) * thresholdPenalty);

                for (int y = minY; y <= columnTopY; y += sampleStep) {
                    double density = sampleDensityOptimized(scratch, x, y, z);
                    int carveMaxY = Math.min(columnTopY, y + sampleStep - 1);
                    for (int yy = y; yy <= carveMaxY; yy++) {
                        if (SurfaceFluidBoundaryPlan.protects(surfaceFluidBoundaries, index, yy)) {
                            continue;
                        }
                        double localThreshold = threshold;
                        if (breakColumn && yy >= breakFloorY) {
                            localThreshold += surfaceBreakThresholdBoost;
                        }
                        localThreshold -= verticalEdgeFade[yy - minY];
                        localThreshold = applyBoundaryFade(scratch, localThreshold, index, yy, minY);
                        if (density > localThreshold) {
                            continue;
                        }
                        MatterCavern verticalMatter = matterByY[yy - minY];
                        MatterCavern matter = resolveMatter(scratch, verticalMatter, x, yy, z,
                                index, fluidMaxY, localThreshold);
                        MatterSlice<MatterCavern> cavernSlice = resolveCavernSlice(scratch, chunk, PowerOfTwoCoordinates.floorDivPow2(yy, 4));
                        int localY = yy & 15;
                        if (skipExistingCarved) {
                            if (cavernSlice.get(lx, localY, lz) == null) {
                                writeCavern(cavernSlice, lx, yy, lz, matter, fluidSupportPlan);
                                carved++;
                            }
                            continue;
                        }

                        writeCavern(cavernSlice, lx, yy, lz, matter, fluidSupportPlan);
                        carved++;
                    }
                }
            }
        }

        return carved;
    }

    private boolean hasFallbackCandidates(int[] columnMaxY, double[] clampedWeights, int minY, double minWeight) {
        for (int index = 0; index < 256; index++) {
            if (clampedWeights[index] <= minWeight) {
                continue;
            }

            if (columnMaxY[index] >= minY) {
                return true;
            }
        }

        return false;
    }

    private double sampleDensityOptimized(int x, int y, int z) {
        if (!hasWarp && !hasModules) {
            return sampleDensityNoWarpNoModules(x, y, z);
        }

        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        try {
            return sampleDensityOptimized(scratch, x, y, z);
        } finally {
            scratch.release();
        }
    }

    double sampleDensityOptimized(CaveCarveScratch scratch, int x, int y, int z) {
        if (!hasWarp) {
            if (!hasModules) {
                return sampleDensityNoWarpNoModules(x, y, z);
            }

            return sampleDensityNoWarpModules(scratch, x, y, z);
        }

        if (!hasModules) {
            return sampleDensityWarpOnly(scratch, x, y, z);
        }

        return sampleDensityWarpModules(scratch, x, y, z);
    }

    private void classifyDensityPlane(CaveCarveScratch scratch, int x0, int z0, int y, int[] planeColumnIndices, double[] planeThresholdLimit, int planeCount, boolean[] planeCarve) {
        if (!hasWarp) {
            if (!hasModules) {
                classifyDensityPlaneNoWarpNoModules(x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
                return;
            }

            classifyDensityPlaneNoWarpModules(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
            return;
        }

        if (!hasModules) {
            classifyDensityPlaneWarpOnly(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
            return;
        }

        classifyDensityPlaneWarpModules(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
    }

    private void classifyDensityPlaneAdaptive(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin
    ) {
        if (adaptiveSampleStep <= 1 || planeCount < ADAPTIVE_MIN_PLANE_COLUMNS) {
            classifyDensityPlane(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
            return;
        }

        if (verticalDensityStep > 1 && adaptiveSampleStep == ADAPTIVE_DEEP_SAMPLE_STEP) {
            prepareVerticalDensityPlane(scratch, x0, z0, y);
            classifyDeepAdaptivePlaneFromSamples(scratch, planeColumnIndices, planeThresholdLimit,
                    planeCount, planeCarve, ADAPTIVE_DEEP_SAMPLE_STEP, scratch.adaptivePlaneDensity, 2, 3);
            return;
        }

        if (!hasWarp) {
            if (!hasModules) {
                classifyDensityPlaneAdaptiveNoWarpNoModules(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve, adaptiveSampleStep, adaptiveThresholdMargin);
                return;
            }

            classifyDensityPlaneAdaptiveNoWarpModules(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve, adaptiveSampleStep, adaptiveThresholdMargin);
            return;
        }

        if (!hasModules) {
            classifyDensityPlaneAdaptiveWarpOnly(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve, adaptiveSampleStep, adaptiveThresholdMargin);
            return;
        }

        classifyDensityPlaneAdaptiveWarpModules(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve, adaptiveSampleStep, adaptiveThresholdMargin);
    }

    private void prepareVerticalDensityPlane(CaveCarveScratch scratch, int x0, int z0, int y) {
        int lower = (int) (Math.floorDiv((long) y + worldMinimumY, verticalDensityStep)
                * verticalDensityStep - worldMinimumY);
        int upper = Math.min(densityMaximumY, lower + verticalDensityStep);
        lower = Math.max(0, lower);
        for (CaveFieldModuleState module : modules) {
            if (y < module.minY) {
                upper = Math.min(upper, module.minY - 1);
            } else if (y > module.maxY) {
                lower = Math.max(lower, module.maxY + 1);
            } else {
                lower = Math.max(lower, module.minY);
                upper = Math.min(upper, module.maxY);
            }
        }
        if (scratch.verticalDensityX != x0 || scratch.verticalDensityZ != z0) {
            scratch.verticalDensityX = x0;
            scratch.verticalDensityZ = z0;
            scratch.verticalDensityLowerY = Integer.MIN_VALUE;
            scratch.verticalDensityUpperY = Integer.MIN_VALUE;
        }
        if (scratch.verticalDensityUpperY == lower) {
            double[] previousLower = scratch.verticalDensityLower;
            scratch.verticalDensityLower = scratch.verticalDensityUpper;
            scratch.verticalDensityUpper = previousLower;
            scratch.verticalDensityUpperY = scratch.verticalDensityLowerY;
            scratch.verticalDensityLowerY = lower;
        }
        if (scratch.verticalDensityLowerY != lower) {
            scratch.verticalDensityLowerY = Integer.MIN_VALUE;
            sampleVerticalDensityPlane(scratch, x0, z0, lower, scratch.verticalDensityLower);
            scratch.verticalDensityLowerY = lower;
        }
        if (y == lower) {
            System.arraycopy(scratch.verticalDensityLower, 0, scratch.adaptivePlaneDensity, 0, 9);
            return;
        }
        if (scratch.verticalDensityUpperY != upper) {
            scratch.verticalDensityUpperY = Integer.MIN_VALUE;
            sampleVerticalDensityPlane(scratch, x0, z0, upper, scratch.verticalDensityUpper);
            scratch.verticalDensityUpperY = upper;
        }
        double fraction = (y - lower) / (double) (upper - lower);
        for (int index = 0; index < 9; index++) {
            double lowerDensity = scratch.verticalDensityLower[index];
            scratch.adaptivePlaneDensity[index] = lowerDensity
                    + (scratch.verticalDensityUpper[index] - lowerDensity) * fraction;
        }
    }

    private void sampleVerticalDensityPlane(CaveCarveScratch scratch, int x0, int z0, int y, double[] samples) {
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                samples[x * 3 + z] = sampleDensityOptimized(scratch,
                        x0 + x * ADAPTIVE_DEEP_SAMPLE_STEP, y, z0 + z * ADAPTIVE_DEEP_SAMPLE_STEP);
            }
        }
    }

    private void classifyDensityPlaneNoWarpNoModules(int x0, int z0, int y, int[] planeColumnIndices, double[] planeThresholdLimit, int planeCount, boolean[] planeCarve) {
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int x = x0 + PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int z = z0 + (columnIndex & 15);
            planeCarve[planeIndex] = classifyDensityPointNoWarpNoModules(x, y, z, planeThresholdLimit[planeIndex]);
        }
    }

    private void classifyDensityPlaneNoWarpModules(CaveCarveScratch scratch, int x0, int z0, int y, int[] planeColumnIndices, double[] planeThresholdLimit, int planeCount, boolean[] planeCarve) {
        int activeModuleCount = prepareActiveModules(scratch, y);
        if (activeModuleCount == 0) {
            classifyDensityPlaneNoWarpNoModules(x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
            return;
        }

        CaveFieldModuleState[] localModules = scratch.activeModules;
        double[] remainingMin = scratch.activeModuleRemainingMin;
        double[] remainingMax = scratch.activeModuleRemainingMax;

        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int x = x0 + PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int z = z0 + (columnIndex & 15);
            planeCarve[planeIndex] = classifyDensityPointNoWarpModules(
                    x,
                    y,
                    z,
                    planeThresholdLimit[planeIndex],
                    localModules,
                    activeModuleCount,
                    remainingMin,
                    remainingMax
            );
        }
    }

    private void classifyDensityPlaneWarpOnly(CaveCarveScratch scratch, int x0, int z0, int y, int[] planeColumnIndices, double[] planeThresholdLimit, int planeCount, boolean[] planeCarve) {
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int x = x0 + PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int z = z0 + (columnIndex & 15);
            planeCarve[planeIndex] = classifyDensityPointWarpOnly(scratch, x, y, z, planeThresholdLimit[planeIndex]);
        }
    }

    private void classifyDensityPlaneWarpModules(CaveCarveScratch scratch, int x0, int z0, int y, int[] planeColumnIndices, double[] planeThresholdLimit, int planeCount, boolean[] planeCarve) {
        int activeModuleCount = prepareActiveModules(scratch, y);
        if (activeModuleCount == 0) {
            classifyDensityPlaneWarpOnly(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve);
            return;
        }

        CaveFieldModuleState[] localModules = scratch.activeModules;
        double[] remainingMin = scratch.activeModuleRemainingMin;
        double[] remainingMax = scratch.activeModuleRemainingMax;

        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int x = x0 + PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int z = z0 + (columnIndex & 15);
            planeCarve[planeIndex] = classifyDensityPointWarpModules(
                    scratch,
                    x,
                    y,
                    z,
                    planeThresholdLimit[planeIndex],
                    localModules,
                    activeModuleCount,
                    remainingMin,
                    remainingMax
            );
        }
    }

    private void classifyDensityPlaneAdaptiveNoWarpNoModules(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin
    ) {
        double[] adaptivePlaneDensity = scratch.adaptivePlaneDensity;
        int axisCells = (16 + adaptiveSampleStep - 1) / adaptiveSampleStep;
        int axisSamples = axisCells + 1;
        int[] adaptivePlaneSampleBounds = scratch.adaptivePlaneSampleBounds;
        prepareAdaptivePlaneSampleBounds(scratch, planeColumnIndices, planeCount, adaptiveSampleStep, adaptivePlaneSampleBounds, axisCells);
        for (int sampleXIndex = adaptivePlaneSampleBounds[0]; sampleXIndex <= adaptivePlaneSampleBounds[1]; sampleXIndex++) {
            int sampleLocalX = Math.min(sampleXIndex * adaptiveSampleStep, 16);
            int x = x0 + sampleLocalX;
            int rowOffset = sampleXIndex * axisSamples;
            for (int sampleZIndex = adaptivePlaneSampleBounds[2]; sampleZIndex <= adaptivePlaneSampleBounds[3]; sampleZIndex++) {
                int sampleLocalZ = Math.min(sampleZIndex * adaptiveSampleStep, 16);
                adaptivePlaneDensity[rowOffset + sampleZIndex] = latticeDensity(scratch, x, y, z0 + sampleLocalZ);
            }
        }

        classifyAdaptivePlaneColumnsNoWarpNoModules(
                scratch,
                x0,
                z0,
                y,
                planeColumnIndices,
                planeThresholdLimit,
                planeCount,
                planeCarve,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples
        );
    }

    private void classifyDensityPlaneAdaptiveNoWarpModules(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin
    ) {
        int activeModuleCount = prepareActiveModules(scratch, y);
        if (activeModuleCount == 0) {
            classifyDensityPlaneAdaptiveNoWarpNoModules(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve, adaptiveSampleStep, adaptiveThresholdMargin);
            return;
        }

        CaveFieldModuleState[] localModules = scratch.activeModules;
        double[] remainingMin = scratch.activeModuleRemainingMin;
        double[] remainingMax = scratch.activeModuleRemainingMax;
        double[] adaptivePlaneDensity = scratch.adaptivePlaneDensity;
        int axisCells = (16 + adaptiveSampleStep - 1) / adaptiveSampleStep;
        int axisSamples = axisCells + 1;
        int[] adaptivePlaneSampleBounds = scratch.adaptivePlaneSampleBounds;
        prepareAdaptivePlaneSampleBounds(scratch, planeColumnIndices, planeCount, adaptiveSampleStep, adaptivePlaneSampleBounds, axisCells);
        for (int sampleXIndex = adaptivePlaneSampleBounds[0]; sampleXIndex <= adaptivePlaneSampleBounds[1]; sampleXIndex++) {
            int sampleLocalX = Math.min(sampleXIndex * adaptiveSampleStep, 16);
            int x = x0 + sampleLocalX;
            int rowOffset = sampleXIndex * axisSamples;
            for (int sampleZIndex = adaptivePlaneSampleBounds[2]; sampleZIndex <= adaptivePlaneSampleBounds[3]; sampleZIndex++) {
                int sampleLocalZ = Math.min(sampleZIndex * adaptiveSampleStep, 16);
                adaptivePlaneDensity[rowOffset + sampleZIndex] = latticeDensity(scratch, x, y, z0 + sampleLocalZ);
            }
        }

        classifyAdaptivePlaneColumnsNoWarpModules(
                scratch,
                x0,
                z0,
                y,
                planeColumnIndices,
                planeThresholdLimit,
                planeCount,
                planeCarve,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                localModules,
                activeModuleCount,
                remainingMin,
                remainingMax
        );
    }

    private void classifyDensityPlaneAdaptiveWarpOnly(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin
    ) {
        double[] adaptivePlaneDensity = scratch.adaptivePlaneDensity;
        int axisCells = (16 + adaptiveSampleStep - 1) / adaptiveSampleStep;
        int axisSamples = axisCells + 1;
        int[] adaptivePlaneSampleBounds = scratch.adaptivePlaneSampleBounds;
        prepareAdaptivePlaneSampleBounds(scratch, planeColumnIndices, planeCount, adaptiveSampleStep, adaptivePlaneSampleBounds, axisCells);
        for (int sampleXIndex = adaptivePlaneSampleBounds[0]; sampleXIndex <= adaptivePlaneSampleBounds[1]; sampleXIndex++) {
            int sampleLocalX = Math.min(sampleXIndex * adaptiveSampleStep, 16);
            int x = x0 + sampleLocalX;
            int rowOffset = sampleXIndex * axisSamples;
            for (int sampleZIndex = adaptivePlaneSampleBounds[2]; sampleZIndex <= adaptivePlaneSampleBounds[3]; sampleZIndex++) {
                int sampleLocalZ = Math.min(sampleZIndex * adaptiveSampleStep, 16);
                adaptivePlaneDensity[rowOffset + sampleZIndex] = latticeDensity(scratch, x, y, z0 + sampleLocalZ);
            }
        }

        classifyAdaptivePlaneColumnsWarpOnly(
                scratch,
                x0,
                z0,
                y,
                planeColumnIndices,
                planeThresholdLimit,
                planeCount,
                planeCarve,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples
        );
    }

    private void classifyDensityPlaneAdaptiveWarpModules(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin
    ) {
        int activeModuleCount = prepareActiveModules(scratch, y);
        if (activeModuleCount == 0) {
            classifyDensityPlaneAdaptiveWarpOnly(scratch, x0, z0, y, planeColumnIndices, planeThresholdLimit, planeCount, planeCarve, adaptiveSampleStep, adaptiveThresholdMargin);
            return;
        }

        CaveFieldModuleState[] localModules = scratch.activeModules;
        double[] remainingMin = scratch.activeModuleRemainingMin;
        double[] remainingMax = scratch.activeModuleRemainingMax;
        double[] adaptivePlaneDensity = scratch.adaptivePlaneDensity;
        int axisCells = (16 + adaptiveSampleStep - 1) / adaptiveSampleStep;
        int axisSamples = axisCells + 1;
        int[] adaptivePlaneSampleBounds = scratch.adaptivePlaneSampleBounds;
        prepareAdaptivePlaneSampleBounds(scratch, planeColumnIndices, planeCount, adaptiveSampleStep, adaptivePlaneSampleBounds, axisCells);
        for (int sampleXIndex = adaptivePlaneSampleBounds[0]; sampleXIndex <= adaptivePlaneSampleBounds[1]; sampleXIndex++) {
            int sampleLocalX = Math.min(sampleXIndex * adaptiveSampleStep, 16);
            int x = x0 + sampleLocalX;
            int rowOffset = sampleXIndex * axisSamples;
            for (int sampleZIndex = adaptivePlaneSampleBounds[2]; sampleZIndex <= adaptivePlaneSampleBounds[3]; sampleZIndex++) {
                int sampleLocalZ = Math.min(sampleZIndex * adaptiveSampleStep, 16);
                adaptivePlaneDensity[rowOffset + sampleZIndex] = latticeDensity(scratch, x, y, z0 + sampleLocalZ);
            }
        }

        classifyAdaptivePlaneColumnsWarpModulesSampled(
                scratch,
                x0,
                z0,
                y,
                planeColumnIndices,
                planeThresholdLimit,
                planeCount,
                planeCarve,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                localModules,
                activeModuleCount,
                remainingMin,
                remainingMax
        );
    }

    private void classifyAdaptivePlaneColumnsNoWarpNoModules(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples
    ) {
        double[] adaptivePlanePrediction = scratch.adaptivePlanePrediction;
        double[] adaptivePlaneAmbiguity = scratch.adaptivePlaneAmbiguity;
        prepareAdaptivePlaneColumns(
                scratch,
                planeColumnIndices,
                planeCount,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                adaptivePlanePrediction,
                adaptivePlaneAmbiguity
        );
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            double threshold = planeThresholdLimit[planeIndex] * inverseNormalization;
            double predictedDensity = adaptivePlanePrediction[planeIndex];
            double ambiguityMargin = adaptivePlaneAmbiguity[planeIndex];
            if (isAdaptivePlaneSampleAligned(localX, localZ, adaptiveSampleStep)) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }
            if (predictedDensity <= threshold - ambiguityMargin) {
                planeCarve[planeIndex] = true;
                continue;
            }
            if (predictedDensity > threshold + ambiguityMargin) {
                planeCarve[planeIndex] = false;
                continue;
            }
            if (adaptiveSampleStep >= ADAPTIVE_DEEP_SAMPLE_STEP) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }

            planeCarve[planeIndex] = classifyDensityPointNoWarpNoModules(x0 + localX, y, z0 + localZ, planeThresholdLimit[planeIndex]);
        }
    }

    private void classifyAdaptivePlaneColumnsNoWarpModules(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        double[] adaptivePlanePrediction = scratch.adaptivePlanePrediction;
        double[] adaptivePlaneAmbiguity = scratch.adaptivePlaneAmbiguity;
        prepareAdaptivePlaneColumns(
                scratch,
                planeColumnIndices,
                planeCount,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                adaptivePlanePrediction,
                adaptivePlaneAmbiguity
        );
        double minRemaining = remainingMin[0] * inverseNormalization;
        double maxRemaining = remainingMax[0] * inverseNormalization;
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            double threshold = planeThresholdLimit[planeIndex] * inverseNormalization;
            double predictedDensity = adaptivePlanePrediction[planeIndex];
            double ambiguityMargin = adaptivePlaneAmbiguity[planeIndex];
            if (isAdaptivePlaneSampleAligned(localX, localZ, adaptiveSampleStep)) {
                planeCarve[planeIndex] = classifyDensityPointNoWarpModulesFromExactDensity(
                        x0 + localX,
                        y,
                        z0 + localZ,
                        threshold,
                        predictedDensity,
                        localModules,
                        activeModuleCount,
                        remainingMin,
                        remainingMax
                );
                continue;
            }
            if ((predictedDensity + maxRemaining) <= threshold - ambiguityMargin) {
                planeCarve[planeIndex] = true;
                continue;
            }
            if ((predictedDensity + minRemaining) > threshold + ambiguityMargin) {
                planeCarve[planeIndex] = false;
                continue;
            }
            if (adaptiveSampleStep >= ADAPTIVE_DEEP_SAMPLE_STEP) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }

            planeCarve[planeIndex] = classifyDensityPointNoWarpModules(
                    x0 + localX,
                    y,
                    z0 + localZ,
                    planeThresholdLimit[planeIndex],
                    localModules,
                    activeModuleCount,
                    remainingMin,
                    remainingMax
            );
        }
    }

    private void classifyDeepAdaptivePlaneFromSamples(
            CaveCarveScratch scratch,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples
    ) {
        prepareAdaptiveGeometry(scratch, adaptiveSampleStep, axisCells, axisSamples);
        int[] adaptiveCellZ = scratch.adaptiveCellZ;
        int[] adaptiveRow0 = scratch.adaptiveRow0;
        int[] adaptiveRow1 = scratch.adaptiveRow1;
        double[] adaptiveTx = scratch.adaptiveTx;
        double[] adaptiveTz = scratch.adaptiveTz;
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int cellZ = adaptiveCellZ[columnIndex];
            int row0 = adaptiveRow0[columnIndex];
            int row1 = adaptiveRow1[columnIndex];
            double tx = adaptiveTx[columnIndex];
            double tz = adaptiveTz[columnIndex];
            double d00 = adaptivePlaneDensity[row0 + cellZ];
            double d01 = adaptivePlaneDensity[row0 + cellZ + 1];
            double d10 = adaptivePlaneDensity[row1 + cellZ];
            double d11 = adaptivePlaneDensity[row1 + cellZ + 1];
            double dx0 = d00 + ((d10 - d00) * tx);
            double dx1 = d01 + ((d11 - d01) * tx);
            double predictedDensity = dx0 + ((dx1 - dx0) * tz);
            planeCarve[planeIndex] = predictedDensity <= planeThresholdLimit[planeIndex] * inverseNormalization;
        }
    }

    private void classifyAdaptivePlaneColumnsWarpOnly(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples
    ) {
        double[] adaptivePlanePrediction = scratch.adaptivePlanePrediction;
        double[] adaptivePlaneAmbiguity = scratch.adaptivePlaneAmbiguity;
        prepareAdaptivePlaneColumns(
                scratch,
                planeColumnIndices,
                planeCount,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                adaptivePlanePrediction,
                adaptivePlaneAmbiguity
        );
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            double threshold = planeThresholdLimit[planeIndex] * inverseNormalization;
            double predictedDensity = adaptivePlanePrediction[planeIndex];
            double ambiguityMargin = adaptivePlaneAmbiguity[planeIndex];
            if (isAdaptivePlaneSampleAligned(localX, localZ, adaptiveSampleStep)) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }
            if (predictedDensity <= threshold - ambiguityMargin) {
                planeCarve[planeIndex] = true;
                continue;
            }
            if (predictedDensity > threshold + ambiguityMargin) {
                planeCarve[planeIndex] = false;
                continue;
            }
            if (adaptiveSampleStep >= ADAPTIVE_DEEP_SAMPLE_STEP) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }

            planeCarve[planeIndex] = classifyDensityPointWarpOnly(scratch, x0 + localX, y, z0 + localZ, planeThresholdLimit[planeIndex]);
        }
    }

    private void classifyAdaptivePlaneColumnsWarpModules(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        double[] adaptivePlanePrediction = scratch.adaptivePlanePrediction;
        double[] adaptivePlaneAmbiguity = scratch.adaptivePlaneAmbiguity;
        prepareAdaptivePlaneColumns(
                scratch,
                planeColumnIndices,
                planeCount,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                adaptivePlanePrediction,
                adaptivePlaneAmbiguity
        );
        double minRemaining = remainingMin[0] * inverseNormalization;
        double maxRemaining = remainingMax[0] * inverseNormalization;
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            double threshold = planeThresholdLimit[planeIndex] * inverseNormalization;
            double predictedDensity = adaptivePlanePrediction[planeIndex];
            double ambiguityMargin = adaptivePlaneAmbiguity[planeIndex];
            if (isAdaptivePlaneSampleAligned(localX, localZ, adaptiveSampleStep)) {
                planeCarve[planeIndex] = classifyDensityPointWarpModulesFromExactDensity(
                        scratch,
                        x0 + localX,
                        y,
                        z0 + localZ,
                        threshold,
                        predictedDensity,
                        localModules,
                        activeModuleCount,
                        remainingMin,
                        remainingMax
                );
                continue;
            }
            if ((predictedDensity + maxRemaining) <= threshold - ambiguityMargin) {
                planeCarve[planeIndex] = true;
                continue;
            }
            if ((predictedDensity + minRemaining) > threshold + ambiguityMargin) {
                planeCarve[planeIndex] = false;
                continue;
            }

            planeCarve[planeIndex] = classifyDensityPointWarpModules(
                    scratch,
                    x0 + localX,
                    y,
                    z0 + localZ,
                    planeThresholdLimit[planeIndex],
                    localModules,
                    activeModuleCount,
                    remainingMin,
                    remainingMax
            );
        }
    }

    private void classifyAdaptivePlaneColumnsWarpModulesSampled(
            CaveCarveScratch scratch,
            int x0,
            int z0,
            int y,
            int[] planeColumnIndices,
            double[] planeThresholdLimit,
            int planeCount,
            boolean[] planeCarve,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        if (adaptiveSampleStep >= ADAPTIVE_DEEP_SAMPLE_STEP) {
            classifyDeepAdaptivePlaneFromSamples(
                    scratch,
                    planeColumnIndices,
                    planeThresholdLimit,
                    planeCount,
                    planeCarve,
                    adaptiveSampleStep,
                    adaptivePlaneDensity,
                    axisCells,
                    axisSamples
            );
            return;
        }

        double[] adaptivePlanePrediction = scratch.adaptivePlanePrediction;
        double[] adaptivePlaneAmbiguity = scratch.adaptivePlaneAmbiguity;
        prepareAdaptivePlaneColumns(
                scratch,
                planeColumnIndices,
                planeCount,
                adaptiveSampleStep,
                adaptiveThresholdMargin,
                adaptivePlaneDensity,
                axisCells,
                axisSamples,
                adaptivePlanePrediction,
                adaptivePlaneAmbiguity
        );
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
            int localZ = columnIndex & 15;
            double threshold = planeThresholdLimit[planeIndex] * inverseNormalization;
            double predictedDensity = adaptivePlanePrediction[planeIndex];
            double ambiguityMargin = adaptivePlaneAmbiguity[planeIndex];
            if (isAdaptivePlaneSampleAligned(localX, localZ, adaptiveSampleStep)) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }
            if (predictedDensity <= threshold - ambiguityMargin) {
                planeCarve[planeIndex] = true;
                continue;
            }
            if (predictedDensity > threshold + ambiguityMargin) {
                planeCarve[planeIndex] = false;
                continue;
            }
            if (adaptiveSampleStep >= ADAPTIVE_DEEP_SAMPLE_STEP) {
                planeCarve[planeIndex] = predictedDensity <= threshold;
                continue;
            }

            planeCarve[planeIndex] = classifyDensityPointWarpModules(
                    scratch,
                    x0 + localX,
                    y,
                    z0 + localZ,
                    planeThresholdLimit[planeIndex],
                    localModules,
                    activeModuleCount,
                    remainingMin,
                    remainingMax
            );
        }
    }

    private boolean classifyDensityPointNoWarpNoModules(int x, int y, int z, double thresholdLimit) {
        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        if ((density + detailMinContribution) > thresholdLimit) {
            return false;
        }
        if ((density + detailMaxContribution) <= thresholdLimit) {
            return true;
        }

        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        return density <= thresholdLimit;
    }

    private boolean classifyDensityPointNoWarpModules(
            int x,
            int y,
            int z,
            double thresholdLimit,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        if (activeModuleCount == 0) {
            return classifyDensityPointNoWarpNoModules(x, y, z, thresholdLimit);
        }

        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        if ((density + detailMinContribution + remainingMin[0]) > thresholdLimit) {
            return false;
        }
        if ((density + detailMaxContribution + remainingMax[0]) <= thresholdLimit) {
            return true;
        }

        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        if ((density + remainingMin[0]) > thresholdLimit) {
            return false;
        }
        if ((density + remainingMax[0]) <= thresholdLimit) {
            return true;
        }

        for (int moduleIndex = 0; moduleIndex < activeModuleCount; moduleIndex++) {
            density += localModules[moduleIndex].sample(x, y, z);
            if ((density + remainingMin[moduleIndex + 1]) > thresholdLimit) {
                return false;
            }
            if ((density + remainingMax[moduleIndex + 1]) <= thresholdLimit) {
                return true;
            }
        }

        return density <= thresholdLimit;
    }

    private int snapWarp(int c) {
        int g = warpResolution;
        if (g <= 1) {
            return c;
        }
        if ((g & (g - 1)) == 0) {
            return c & -g;
        }
        return Math.floorDiv(c, g) * g;
    }

    private boolean classifyDensityPointWarpOnly(CaveCarveScratch scratch, int x, int y, int z, double thresholdLimit) {
        int sx = snapWarp(x);
        int sy = snapWarp(y);
        int sz = snapWarp(z);
        int warpSlot = prepareWarpSample(scratch, sx, sy, sz);
        double warpA = scratch.warpCacheA[warpSlot];
        double warpB = scratch.warpCacheB[warpSlot];
        double warpedX = x + (warpA * warpStrength);
        double warpedY = y + (warpB * warpStrength);
        double warpedZ = z + ((warpA - warpB) * 0.5D * warpStrength);
        double density = baseDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * baseWeight;
        if ((density + detailMinContribution) > thresholdLimit) {
            return false;
        }
        if ((density + detailMaxContribution) <= thresholdLimit) {
            return true;
        }

        density += detailDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * detailWeight;
        return density <= thresholdLimit;
    }

    private boolean classifyDensityPointWarpModules(
            CaveCarveScratch scratch,
            int x,
            int y,
            int z,
            double thresholdLimit,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        if (activeModuleCount == 0) {
            return classifyDensityPointWarpOnly(scratch, x, y, z, thresholdLimit);
        }

        int sx = snapWarp(x);
        int sy = snapWarp(y);
        int sz = snapWarp(z);
        int warpSlot = prepareWarpSample(scratch, sx, sy, sz);
        double warpA = scratch.warpCacheA[warpSlot];
        double warpB = scratch.warpCacheB[warpSlot];
        double warpedX = x + (warpA * warpStrength);
        double warpedY = y + (warpB * warpStrength);
        double warpedZ = z + ((warpA - warpB) * 0.5D * warpStrength);
        double density = baseDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * baseWeight;
        if ((density + detailMinContribution + remainingMin[0]) > thresholdLimit) {
            return false;
        }
        if ((density + detailMaxContribution + remainingMax[0]) <= thresholdLimit) {
            return true;
        }

        density += detailDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * detailWeight;
        if ((density + remainingMin[0]) > thresholdLimit) {
            return false;
        }
        if ((density + remainingMax[0]) <= thresholdLimit) {
            return true;
        }

        for (int moduleIndex = 0; moduleIndex < activeModuleCount; moduleIndex++) {
            density += localModules[moduleIndex].sample(warpedX, warpedY, warpedZ);
            if ((density + remainingMin[moduleIndex + 1]) > thresholdLimit) {
                return false;
            }
            if ((density + remainingMax[moduleIndex + 1]) <= thresholdLimit) {
                return true;
            }
        }

        return density <= thresholdLimit;
    }

    private boolean classifyDensityPointNoWarpModulesFromExactDensity(
            int x,
            int y,
            int z,
            double threshold,
            double density,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        if (activeModuleCount == 0) {
            return density <= threshold;
        }

        double minRemaining = remainingMin[0] * inverseNormalization;
        double maxRemaining = remainingMax[0] * inverseNormalization;
        if ((density + minRemaining) > threshold) {
            return false;
        }
        if ((density + maxRemaining) <= threshold) {
            return true;
        }

        for (int moduleIndex = 0; moduleIndex < activeModuleCount; moduleIndex++) {
            density += localModules[moduleIndex].sample(x, y, z) * inverseNormalization;
            if ((density + (remainingMin[moduleIndex + 1] * inverseNormalization)) > threshold) {
                return false;
            }
            if ((density + (remainingMax[moduleIndex + 1] * inverseNormalization)) <= threshold) {
                return true;
            }
        }

        return density <= threshold;
    }

    private boolean classifyDensityPointWarpModulesFromExactDensity(
            CaveCarveScratch scratch,
            int x,
            int y,
            int z,
            double threshold,
            double density,
            CaveFieldModuleState[] localModules,
            int activeModuleCount,
            double[] remainingMin,
            double[] remainingMax
    ) {
        if (activeModuleCount == 0) {
            return density <= threshold;
        }

        double minRemaining = remainingMin[0] * inverseNormalization;
        double maxRemaining = remainingMax[0] * inverseNormalization;
        if ((density + minRemaining) > threshold) {
            return false;
        }
        if ((density + maxRemaining) <= threshold) {
            return true;
        }

        int sx = snapWarp(x);
        int sy = snapWarp(y);
        int sz = snapWarp(z);
        int warpSlot = prepareWarpSample(scratch, sx, sy, sz);
        double warpA = scratch.warpCacheA[warpSlot];
        double warpB = scratch.warpCacheB[warpSlot];
        double warpedX = x + (warpA * warpStrength);
        double warpedY = y + (warpB * warpStrength);
        double warpedZ = z + ((warpA - warpB) * 0.5D * warpStrength);
        for (int moduleIndex = 0; moduleIndex < activeModuleCount; moduleIndex++) {
            density += localModules[moduleIndex].sample(warpedX, warpedY, warpedZ) * inverseNormalization;
            if ((density + (remainingMin[moduleIndex + 1] * inverseNormalization)) > threshold) {
                return false;
            }
            if ((density + (remainingMax[moduleIndex + 1] * inverseNormalization)) <= threshold) {
                return true;
            }
        }

        return density <= threshold;
    }

    private boolean isAdaptivePlaneSampleAligned(int localX, int localZ, int adaptiveSampleStep) {
        if ((adaptiveSampleStep & (adaptiveSampleStep - 1)) == 0) {
            int mask = adaptiveSampleStep - 1;
            return (localX & mask) == 0 && (localZ & mask) == 0;
        }
        return localX % adaptiveSampleStep == 0 && localZ % adaptiveSampleStep == 0;
    }

    private void prepareAdaptivePlaneSampleBounds(
            CaveCarveScratch scratch,
            int[] planeColumnIndices,
            int planeCount,
            int adaptiveSampleStep,
            int[] adaptivePlaneSampleBounds,
            int axisCells
    ) {
        prepareAdaptiveGeometry(scratch, adaptiveSampleStep, axisCells, axisCells + 1);
        int[] adaptiveCellX = scratch.adaptiveCellX;
        int[] adaptiveCellZ = scratch.adaptiveCellZ;
        int minSampleX = axisCells;
        int maxSampleX = 0;
        int minSampleZ = axisCells;
        int maxSampleZ = 0;

        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int sampleX = adaptiveCellX[columnIndex];
            int sampleZ = adaptiveCellZ[columnIndex];
            if (sampleX < minSampleX) {
                minSampleX = sampleX;
            }
            if (sampleX + 1 > maxSampleX) {
                maxSampleX = sampleX + 1;
            }
            if (sampleZ < minSampleZ) {
                minSampleZ = sampleZ;
            }
            if (sampleZ + 1 > maxSampleZ) {
                maxSampleZ = sampleZ + 1;
            }
        }

        adaptivePlaneSampleBounds[0] = minSampleX;
        adaptivePlaneSampleBounds[1] = maxSampleX;
        adaptivePlaneSampleBounds[2] = minSampleZ;
        adaptivePlaneSampleBounds[3] = maxSampleZ;
    }

    private void prepareAdaptivePlaneColumns(
            CaveCarveScratch scratch,
            int[] planeColumnIndices,
            int planeCount,
            int adaptiveSampleStep,
            double adaptiveThresholdMargin,
            double[] adaptivePlaneDensity,
            int axisCells,
            int axisSamples,
            double[] adaptivePlanePrediction,
            double[] adaptivePlaneAmbiguity
    ) {
        prepareAdaptiveGeometry(scratch, adaptiveSampleStep, axisCells, axisSamples);
        int[] adaptiveCellZ = scratch.adaptiveCellZ;
        int[] adaptiveRow0 = scratch.adaptiveRow0;
        int[] adaptiveRow1 = scratch.adaptiveRow1;
        double[] adaptiveTx = scratch.adaptiveTx;
        double[] adaptiveTz = scratch.adaptiveTz;
        for (int planeIndex = 0; planeIndex < planeCount; planeIndex++) {
            int columnIndex = planeColumnIndices[planeIndex];
            int cellZ = adaptiveCellZ[columnIndex];
            int row0 = adaptiveRow0[columnIndex];
            int row1 = adaptiveRow1[columnIndex];
            double tx = adaptiveTx[columnIndex];
            double tz = adaptiveTz[columnIndex];
            double d00 = adaptivePlaneDensity[row0 + cellZ];
            double d01 = adaptivePlaneDensity[row0 + cellZ + 1];
            double d10 = adaptivePlaneDensity[row1 + cellZ];
            double d11 = adaptivePlaneDensity[row1 + cellZ + 1];
            double dx0 = d00 + ((d10 - d00) * tx);
            double dx1 = d01 + ((d11 - d01) * tx);
            adaptivePlanePrediction[planeIndex] = dx0 + ((dx1 - dx0) * tz);
            double minDensity = Math.min(Math.min(d00, d01), Math.min(d10, d11));
            double maxDensity = Math.max(Math.max(d00, d01), Math.max(d10, d11));
            adaptivePlaneAmbiguity[planeIndex] = adaptiveThresholdMargin + ((maxDensity - minDensity) * ADAPTIVE_LOCAL_RANGE_SCALE);
        }
    }

    private void prepareAdaptiveGeometry(CaveCarveScratch scratch, int adaptiveSampleStep, int axisCells, int axisSamples) {
        if (scratch.adaptiveGeometryStep == adaptiveSampleStep && scratch.adaptiveGeometryAxisCells == axisCells) {
            return;
        }

        for (int columnIndex = 0; columnIndex < 256; columnIndex++) {
            int localX = columnIndex >> 4;
            int localZ = columnIndex & 15;
            int cellX = Math.min(localX / adaptiveSampleStep, axisCells - 1);
            int cellZ = Math.min(localZ / adaptiveSampleStep, axisCells - 1);
            int x0 = cellX * adaptiveSampleStep;
            int z0 = cellZ * adaptiveSampleStep;
            int x1 = Math.min(x0 + adaptiveSampleStep, 16);
            int z1 = Math.min(z0 + adaptiveSampleStep, 16);
            scratch.adaptiveCellX[columnIndex] = cellX;
            scratch.adaptiveCellZ[columnIndex] = cellZ;
            scratch.adaptiveRow0[columnIndex] = cellX * axisSamples;
            scratch.adaptiveRow1[columnIndex] = (cellX + 1) * axisSamples;
            scratch.adaptiveTx[columnIndex] = x1 == x0 ? 0D : (localX - x0) / (double) (x1 - x0);
            scratch.adaptiveTz[columnIndex] = z1 == z0 ? 0D : (localZ - z0) / (double) (z1 - z0);
        }

        scratch.adaptiveGeometryStep = adaptiveSampleStep;
        scratch.adaptiveGeometryAxisCells = axisCells;
    }

    private double latticeDensity(CaveCarveScratch scratch, int x, int y, int z) {
        int latticeMask = (1 << CaveDensityGrid.LATTICE_SHIFT) - 1;
        if (((x | z) & latticeMask) != 0) {
            return samplePlaneDensity(scratch, x, y, z);
        }
        int latticeX = x >> CaveDensityGrid.LATTICE_SHIFT;
        int latticeZ = z >> CaveDensityGrid.LATTICE_SHIFT;
        int slot = ((latticeX & 3) << 2) | (latticeZ & 3);
        CaveDensityGrid.Column column = parallelDensity ? scratch.densityColumns[slot] : null;
        if (column == null || !column.matches(densityOwner, latticeX, latticeZ)) {
            column = densityGrid.column(densityOwner, densityMaximumY + 1, latticeX, latticeZ);
            if (parallelDensity) {
                scratch.densityColumns[slot] = column;
            }
        }
        if (column == null) {
            return samplePlaneDensity(scratch, x, y, z);
        }
        double cached = column.get(y);
        if (!Double.isNaN(cached)) {
            densityGrid.densityMeter().hit();
            return cached;
        }
        long started = System.nanoTime();
        double density = samplePlaneDensity(scratch, x, y, z);
        densityGrid.densityMeter().miss(System.nanoTime() - started);
        column.set(y, density);
        return density;
    }

    private double samplePlaneDensity(CaveCarveScratch scratch, int x, int y, int z) {
        if (!hasWarp) {
            return sampleDensityNoWarpNoModules(x, y, z);
        }
        int activeModuleCount = hasModules ? prepareActiveModules(scratch, y) : 0;
        if (activeModuleCount == 0) {
            return sampleDensityWarpOnly(scratch, x, y, z);
        }
        return sampleDensityWarpModules(scratch, x, y, z, scratch.activeModules, activeModuleCount);
    }

    private double sampleDensityNoWarpNoModules(int x, int y, int z) {
        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        return density * inverseNormalization;
    }

    private double sampleDensityNoWarpModules(CaveCarveScratch scratch, int x, int y, int z) {
        int activeModuleCount = prepareActiveModules(scratch, y);
        if (activeModuleCount == 0) {
            return sampleDensityNoWarpNoModules(x, y, z);
        }

        CaveFieldModuleState[] localModules = scratch.activeModules;
        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        for (int moduleIndex = 0; moduleIndex < activeModuleCount; moduleIndex++) {
            CaveFieldModuleState module = localModules[moduleIndex];
            double moduleDensity = module.density.sampleSigned3D(x, y, z) - module.threshold;
            if (module.invert) {
                moduleDensity = -moduleDensity;
            }

            density += moduleDensity * module.weight;
        }

        return density * inverseNormalization;
    }

    private double sampleDensityWarpOnly(CaveCarveScratch scratch, int x, int y, int z) {
        int sx = snapWarp(x);
        int sy = snapWarp(y);
        int sz = snapWarp(z);
        int warpSlot = prepareWarpSample(scratch, sx, sy, sz);
        double warpA = scratch.warpCacheA[warpSlot];
        double warpB = scratch.warpCacheB[warpSlot];
        double warpedX = x + (warpA * warpStrength);
        double warpedY = y + (warpB * warpStrength);
        double warpedZ = z + ((warpA - warpB) * 0.5D * warpStrength);
        double density = baseDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * baseWeight;
        density += detailDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * detailWeight;
        return density * inverseNormalization;
    }

    private double sampleDensityWarpModules(CaveCarveScratch scratch, int x, int y, int z) {
        int activeModuleCount = prepareActiveModules(scratch, y);
        if (activeModuleCount == 0) {
            return sampleDensityWarpOnly(scratch, x, y, z);
        }

        CaveFieldModuleState[] localModules = scratch.activeModules;
        return sampleDensityWarpModules(scratch, x, y, z, localModules, activeModuleCount);
    }

    private double sampleDensityWarpModules(CaveCarveScratch scratch, int x, int y, int z, CaveFieldModuleState[] localModules, int activeModuleCount) {
        int sx = snapWarp(x);
        int sy = snapWarp(y);
        int sz = snapWarp(z);
        int warpSlot = prepareWarpSample(scratch, sx, sy, sz);
        double warpA = scratch.warpCacheA[warpSlot];
        double warpB = scratch.warpCacheB[warpSlot];
        double warpedX = x + (warpA * warpStrength);
        double warpedY = y + (warpB * warpStrength);
        double warpedZ = z + ((warpA - warpB) * 0.5D * warpStrength);
        double density = baseDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * baseWeight;
        density += detailDensity.sampleSigned3D(warpedX, warpedY, warpedZ) * detailWeight;
        for (int moduleIndex = 0; moduleIndex < activeModuleCount; moduleIndex++) {
            CaveFieldModuleState module = localModules[moduleIndex];
            double moduleDensity = module.density.sampleSigned3D(warpedX, warpedY, warpedZ) - module.threshold;
            if (module.invert) {
                moduleDensity = -moduleDensity;
            }

            density += moduleDensity * module.weight;
        }

        return density * inverseNormalization;
    }

    private int prepareWarpSample(CaveCarveScratch scratch, int sx, int sy, int sz) {
        int slot = mixWarpKey(sx, sy, sz) & (scratch.warpCacheX.length - 1);
        if (scratch.warpCacheSet[slot]
                && scratch.warpCacheX[slot] == sx
                && scratch.warpCacheY[slot] == sy
                && scratch.warpCacheZ[slot] == sz) {
            return slot;
        }

        scratch.warpCacheSet[slot] = true;
        scratch.warpCacheX[slot] = sx;
        scratch.warpCacheY[slot] = sy;
        scratch.warpCacheZ[slot] = sz;
        scratch.warpCacheA[slot] = warpDensity.sampleSigned3D(sx, sy, sz);
        scratch.warpCacheB[slot] = warpDensity.sampleSigned3D(sx + 31.37D, sy - 17.21D, sz + 23.91D);
        return slot;
    }

    private static int mixWarpKey(int sx, int sy, int sz) {
        int hash = sx * 73428767;
        hash ^= sy * 91227153;
        hash ^= sz * 43828939;
        hash ^= hash >>> 16;
        return hash;
    }

    private int prepareActiveModules(CaveCarveScratch scratch, int y) {
        CaveFieldModuleState[] configuredModules = modules;
        int configuredCount = configuredModules.length;
        if (configuredCount == 0) {
            return 0;
        }

        // Pure function of (y, modules). A scratch serves one carver between borrow and release, and borrowing
        // clears activeModulesY, so the band selection and prefix sums only change when y does.
        if (scratch.activeModulesY == y) {
            return scratch.activeModuleCount;
        }

        if (scratch.activeModules.length < configuredCount) {
            scratch.activeModules = new CaveFieldModuleState[configuredCount];
        }

        int activeCount = 0;
        for (int moduleIndex = 0; moduleIndex < configuredCount; moduleIndex++) {
            CaveFieldModuleState module = configuredModules[moduleIndex];
            if (y < module.minY || y > module.maxY) {
                continue;
            }

            scratch.activeModules[activeCount] = module;
            activeCount++;
        }

        if (scratch.activeModuleRemainingMin.length < activeCount + 1) {
            scratch.activeModuleRemainingMin = new double[activeCount + 1];
            scratch.activeModuleRemainingMax = new double[activeCount + 1];
        }

        scratch.activeModuleRemainingMin[activeCount] = 0D;
        scratch.activeModuleRemainingMax[activeCount] = 0D;
        for (int moduleIndex = activeCount - 1; moduleIndex >= 0; moduleIndex--) {
            CaveFieldModuleState module = scratch.activeModules[moduleIndex];
            scratch.activeModuleRemainingMin[moduleIndex] = scratch.activeModuleRemainingMin[moduleIndex + 1] + module.minContribution;
            scratch.activeModuleRemainingMax[moduleIndex] = scratch.activeModuleRemainingMax[moduleIndex + 1] + module.maxContribution;
        }

        scratch.activeModulesY = y;
        scratch.activeModuleCount = activeCount;
        return activeCount;
    }

    private MatterSlice<MatterCavern> resolveCavernSlice(CaveCarveScratch scratch, MantleChunk<Matter> chunk, int sectionIndex) {
        @SuppressWarnings("unchecked")
        MatterSlice<MatterCavern> cachedSlice = (MatterSlice<MatterCavern>) scratch.sectionSlices[sectionIndex];
        if (cachedSlice != null) {
            return cachedSlice;
        }

        Matter sectionMatter = scratch.sectionMatter[sectionIndex];
        if (sectionMatter == null) {
            sectionMatter = chunk.getOrCreate(sectionIndex);
            scratch.sectionMatter[sectionIndex] = sectionMatter;
        }

        MatterSlice<MatterCavern> resolvedSlice = sectionMatter.slice(MatterCavern.class);
        scratch.sectionSlices[sectionIndex] = resolvedSlice;
        return resolvedSlice;
    }

    private MatterCavern[] prepareMatterByYTable(CaveCarveScratch scratch, int minY, int maxY) {
        int size = Math.max(0, maxY - minY + 1);
        if (scratch.matterByY.length < size) {
            scratch.matterByY = new MatterCavern[size];
        }

        MatterCavern[] matterByY = scratch.matterByY;
        boolean allowLava = profile.isAllowLava();
        int lavaHeight = engine.getDimension().getCaveLavaHeight();

        for (int y = minY; y <= maxY; y++) {
            int offset = y - minY;
            if (allowLava && y <= lavaHeight) {
                matterByY[offset] = carveLava;
                continue;
            }
            if (!allowLava && y <= lavaHeight) {
                matterByY[offset] = carveForcedAir;
                continue;
            }

            matterByY[offset] = carveAir;
        }

        return matterByY;
    }

    private MatterCavern resolveMatter(CaveCarveScratch scratch, MatterCavern verticalMatter, int x, int y, int z,
                                       int columnIndex, int[] fluidMaxY, double localThreshold) {
        if (verticalMatter != carveLava
                && y <= fluidMaxY[columnIndex]
                && isAquiferCandidate(scratch, x, y, z, localThreshold)) {
            return carveFluid;
        }
        return verticalMatter;
    }

    private boolean isAquiferCandidate(CaveCarveScratch scratch, int x, int y, int z, double localThreshold) {
        double depthFactor = Math.max(0D, Math.min(1.5D, (fluidHeight - y) / 48D));
        double cutoff = 0.35D + (depthFactor * 0.2D);
        if (detailDensity.sampleSigned3D(x, y * 0.5D, z) <= cutoff) {
            return false;
        }
        return !fluidRequiresFloor || hasAquiferCupSupport(scratch, x, y, z, localThreshold);
    }

    private boolean isAquiferCandidate(int x, int y, int z, double localThreshold) {
        CaveCarveScratch scratch = CaveCarveScratch.borrow();
        try {
            return isAquiferCandidate(scratch, x, y, z, localThreshold);
        } finally {
            scratch.release();
        }
    }

    private boolean hasAquiferCupSupport(CaveCarveScratch scratch, int x, int y, int z, double threshold) {
        int floorY = Math.max(0, y - 1);
        int deepFloorY = Math.max(0, y - 2);
        int aboveY = Math.min(aquiferCeilingY, y + 1);
        if (!isDensitySolid(scratch, x, floorY, z, threshold)) {
            return false;
        }
        if (!isDensitySolid(scratch, x, deepFloorY, z, threshold - 0.05D)) {
            return false;
        }

        int support = 0;
        int misses = 0;
        if (isDensitySolid(scratch, x + 1, y, z, threshold)) {
            support++;
        } else {
            misses++;
        }
        if (isDensitySolid(scratch, x - 1, y, z, threshold)) {
            support++;
        } else if (++misses >= 2) {
            return false;
        }
        if (isDensitySolid(scratch, x, y, z + 1, threshold)) {
            support++;
        } else if (++misses >= 2) {
            return false;
        }
        if (isDensitySolid(scratch, x, y, z - 1, threshold)) {
            support++;
            if (support >= 4) {
                return true;
            }
        } else if (++misses >= 2) {
            return false;
        }
        if (isDensitySolid(scratch, x, aboveY, z, threshold)) {
            support++;
        }
        return support >= 4;
    }

    private boolean isDensitySolid(CaveCarveScratch scratch, int x, int y, int z, double threshold) {
        return sampleDensityOptimized(scratch, x, y, z) > threshold;
    }

    private void writeCavern(MatterSlice<MatterCavern> cavernSlice, int localX, int y, int localZ,
                             MatterCavern matter, CaveFluidSupportPlan fluidSupportPlan) {
        cavernSlice.set(localX, y & 15, localZ, matter);
        if (probe != null) probe.record(profile, localX, y, localZ);
        if (fluidSupportPlan != null && matter == carveFluid) {
            fluidSupportPlan.add(localX, y, localZ, carveFluid, carveAir);
        }
    }

    private void prepareSectionCaches(CaveCarveScratch scratch, int minY, int maxY) {
        int minSection = Math.max(0, PowerOfTwoCoordinates.floorDivPow2(minY, 4));
        int maxSection = Math.max(minSection, PowerOfTwoCoordinates.floorDivPow2(maxY, 4));
        int requiredSections = maxSection + 1;
        if (scratch.sectionMatter.length < requiredSections) {
            scratch.sectionMatter = new Matter[requiredSections];
            scratch.sectionSlices = new MatterSlice<?>[requiredSections];
            return;
        }

        for (int section = minSection; section <= maxSection; section++) {
            scratch.sectionMatter[section] = null;
            scratch.sectionSlices[section] = null;
        }
    }

    private double clampColumnWeight(double weight) {
        if (Double.isNaN(weight) || Double.isInfinite(weight)) {
            return 0D;
        }

        if (weight <= 0D) {
            return 0D;
        }

        if (weight >= 1D) {
            return 1D;
        }

        return weight;
    }

    private double applyBoundaryFade(
            CaveCarveScratch scratch,
            double threshold,
            int columnIndex,
            int y,
            int minY
    ) {
        double faded = applyCeilingFade(scratch, threshold, columnIndex, y, minY);
        double openness = scratch.corridor.openness(columnIndex >> 4, y, columnIndex & 15);
        if (openness >= 1D) {
            return faded;
        }
        if (openness <= 0D) {
            return Double.NEGATIVE_INFINITY;
        }
        double closureThreshold = scratch.surfaceClosureThreshold[y - minY];
        return faded <= closureThreshold ? faded : closureThreshold + ((faded - closureThreshold) * openness);
    }

    private double applyCeilingFade(
            CaveCarveScratch scratch,
            double threshold,
            int columnIndex,
            int y,
            int minY
    ) {
        double relief = scratch.wallRelief[columnIndex];
        if (relief > 0D) {
            int x = scratch.originX + (columnIndex >> 4);
            int z = scratch.originZ + (columnIndex & 15);
            threshold += relief * wallRelief.sample(x, y, z);
        }
        if (!scratch.surfaceCeilingColumn[columnIndex]) {
            return threshold;
        }

        int ceilingDistance = scratch.columnMaxY[columnIndex] - y;
        if (ceilingDistance < 0 || ceilingDistance >= SURFACE_CEILING_FADE_DEPTH) {
            return threshold;
        }

        double closureThreshold = scratch.surfaceClosureThreshold[y - minY];
        if (threshold <= closureThreshold) {
            return threshold;
        }

        double progress = ceilingDistance / (double) SURFACE_CEILING_FADE_DEPTH;
        double smooth = progress * progress * (3D - (2D * progress));
        return closureThreshold + ((threshold - closureThreshold) * smooth);
    }

    private void prepareSurfaceClosureThresholdTable(CaveCarveScratch scratch, int minY, int maxY) {
        int size = Math.max(0, maxY - minY + 1);
        if (scratch.surfaceClosureThreshold.length < size) {
            scratch.surfaceClosureThreshold = new double[size];
        }

        double baseMinimum = -Math.abs(baseWeight) - Math.abs(detailWeight);
        for (int y = minY; y <= maxY; y++) {
            double minimumDensity = baseMinimum;
            for (CaveFieldModuleState module : modules) {
                if (y < module.minY || y > module.maxY) {
                    continue;
                }
                minimumDensity += Math.min(module.minContribution, module.maxContribution);
            }
            scratch.surfaceClosureThreshold[y - minY] =
                    (minimumDensity * inverseNormalization) - SURFACE_CEILING_SOLID_EPSILON;
        }
    }

    private double[] prepareVerticalEdgeFadeTable(CaveCarveScratch scratch, int minY, int maxY) {
        int size = Math.max(0, maxY - minY + 1);
        if (scratch.verticalEdgeFade.length < size) {
            scratch.verticalEdgeFade = new double[size];
        }

        double[] verticalEdgeFade = scratch.verticalEdgeFade;
        int fadeRange = Math.max(0, profile.getVerticalEdgeFade());
        double fadeStrength = Math.max(0D, profile.getVerticalEdgeFadeStrength());
        if (size <= 0 || fadeRange <= 0 || maxY <= minY || fadeStrength <= 0D) {
            Arrays.fill(verticalEdgeFade, 0, size, 0D);
            return verticalEdgeFade;
        }

        for (int y = minY; y <= maxY; y++) {
            int floorDistance = y - minY;
            int ceilingDistance = maxY - y;
            int edgeDistance = Math.min(floorDistance, ceilingDistance);
            int offsetIndex = y - minY;
            if (edgeDistance >= fadeRange) {
                verticalEdgeFade[offsetIndex] = 0D;
                continue;
            }

            double t = Math.max(0D, Math.min(1D, edgeDistance / (double) fadeRange));
            double smooth = t * t * (3D - (2D * t));
            verticalEdgeFade[offsetIndex] = (1D - smooth) * fadeStrength;
        }

        return verticalEdgeFade;
    }

    private record WarpFieldKey(CaveFieldKey field) {
    }

    private record ModuleFieldKey(CaveFieldKey field, int minY, int maxY, long weight, long threshold, boolean invert) {
    }

    private record DensityFieldKey(boolean warp, CaveFieldKey warpField, long warpStrength, CaveFieldKey base, long baseWeight,
                                   CaveFieldKey detail, long detailWeight, long inverseNormalization,
                                   List<ModuleFieldKey> modules) {
    }
}
