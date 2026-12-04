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

import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;

import java.util.ArrayList;
import java.util.List;

/**
 * Carves one cave profile into mantle chunks. A carve plans the chunk's columns, then runs the pass the profile's
 * sampling calls for: exact or adaptive planes, the cell kernel, or the coarse lattice with its per-column
 * fallback. The density, warp and module variants are fixed at construction behind {@link CaveDensitySampler}.
 */
public class IrisCaveCarver3D {
    private static final int STANDALONE_DENSITY_GRID_COLUMNS = 1024;
    private static final long BASE_DENSITY_SALT = 934_447L;
    private static final long DETAIL_DENSITY_SALT = 612_991L;
    private static final long WARP_DENSITY_SALT = 770_713L;
    private static final long SURFACE_BREAK_SALT = 341_219L;
    private static final long THRESHOLD_SALT = 489_112L;
    private static final long FIRST_MODULE_SALT = 1_000_003L;
    private static final long MODULE_SALT_STRIDE = 65_537L;

    private final Engine engine;
    private final IrisCaveProfile profile;
    private final ThreadSlots<Boolean> carving = new ThreadSlots<>(() -> false);
    private final ThreadSlots<CaveCarveScratch> scratchCache = new ThreadSlots<>(CaveCarveScratch::new);
    private final CaveDensityField field;
    private final boolean warped;
    private final CaveDensitySampler sampler;
    private final CaveLatticeCache latticeCache;
    private final CavePlaneClassifier planes;
    private final CaveMatterResolver matter;
    private final CaveColumnPlanner columnPlanner;
    private final int verticalDensityStep;
    private final CavePlanePass planePass;
    private final CaveCellPass cellPass;
    private final CaveLatticePass latticePass;
    private final CaveFallbackPass fallbackPass;

    public IrisCaveCarver3D(Engine engine, IrisCaveProfile profile) {
        this(engine, profile, new CaveDensityGrid(STANDALONE_DENSITY_GRID_COLUMNS));
    }

    IrisCaveCarver3D(Engine engine, IrisCaveProfile profile, CaveDensityGrid densityGrid) {
        this.engine = engine;
        this.profile = profile;
        PackRuntime runtime = PackRuntime.of(engine, engine.getData());
        RNG baseRng = new RNG(engine.getSeedManager().getCarve());
        NoiseProgram baseDensity = compile(profile.getBaseDensityStyle().create(baseRng.nextParallelRNG(BASE_DENSITY_SALT), runtime));
        NoiseProgram detailDensity = compile(profile.getDetailDensityStyle().create(baseRng.nextParallelRNG(DETAIL_DENSITY_SALT), runtime));
        CaveWarp warp = new CaveWarp(compile(profile.getWarpStyle().create(baseRng.nextParallelRNG(WARP_DENSITY_SALT), runtime)),
                profile.getWarpStrength());
        CNG surfaceBreakDensity = profile.getSurfaceBreakStyle().create(baseRng.nextParallelRNG(SURFACE_BREAK_SALT), runtime);
        RNG thresholdRng = baseRng.nextParallelRNG(THRESHOLD_SALT);
        this.field = new CaveDensityField(baseDensity, detailDensity, compileModules(profile, baseRng, runtime), profile);
        this.warped = warp.isActive();
        this.sampler = warped ? new WarpedCaveDensity(field, warp) : new UnwarpedCaveDensity(field);
        this.verticalDensityStep = field.fixedStyles ? Math.max(1, engine.getDimension().getCaveDensitySamplingStep()) : 1;
        int densityMaximumY = engine.getWorld().getHeight() - 1;
        this.latticeCache = new CaveLatticeCache(densityGrid, field, warp, sampler, densityMaximumY);
        this.planes = new CavePlaneClassifier(sampler, latticeCache, field, verticalDensityStep,
                engine.getWorld().minHeight(), densityMaximumY);
        this.matter = new CaveMatterResolver(field, sampler, profile.isFluidRequiresFloor(),
                engine.getDimension().getFluidHeight(), engine.getHeight() - 1);
        this.columnPlanner = new CaveColumnPlanner(engine, profile, runtime, surfaceBreakDensity, thresholdRng, field, matter);
        CaveParallelDensity parallel = new CaveParallelDensity(field, sampler);
        this.planePass = new CavePlanePass(planes, parallel, matter, field);
        this.cellPass = new CaveCellPass(new CaveCellClassifier(planes, field), sampler, latticeCache, parallel, matter, warped);
        this.latticePass = new CaveLatticePass(sampler, parallel, matter);
        this.fallbackPass = new CaveFallbackPass(sampler, matter);
    }

    private static NoiseProgram compile(CNG generator) {
        return NoiseProgram.compileSigned3D(generator);
    }

    private static CaveFieldModuleState[] compileModules(IrisCaveProfile profile, RNG baseRng, PackRuntime runtime) {
        List<CaveFieldModuleState> modules = new ArrayList<>();
        long salt = FIRST_MODULE_SALT;
        for (IrisCaveFieldModule module : profile.getModules()) {
            CNG density = module.getStyle().create(baseRng.nextParallelRNG(salt), runtime);
            modules.add(new CaveFieldModuleState(module, compile(density)));
            salt += MODULE_SALT_STRIDE;
        }
        return modules.toArray(new CaveFieldModuleState[0]);
    }

    public static CaveCellCounters cellCounters() {
        return CaveCellCounters.snapshot();
    }

    public int carve(MantleWriter writer, int chunkX, int chunkZ) {
        return carve(writer, chunkX, chunkZ, null, 0D, 0D, null, null);
    }

    public int carve(MantleWriter writer, int chunkX, int chunkZ, double[] columnWeights, double minWeight, double thresholdPenalty) {
        return carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty, null, null);
    }

    public int carve(MantleWriter writer, int chunkX, int chunkZ, double[] columnWeights, double minWeight, double thresholdPenalty,
                     IrisRange worldYRange) {
        return carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty, worldYRange, null);
    }

    public int carve(MantleWriter writer, int chunkX, int chunkZ, double[] columnWeights, double minWeight, double thresholdPenalty,
                     IrisRange worldYRange, int[] precomputedSurfaceHeights) {
        return carve(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty, worldYRange, precomputedSurfaceHeights, null);
    }

    public int carve(MantleWriter writer, int chunkX, int chunkZ, double[] columnWeights, double minWeight, double thresholdPenalty,
                     IrisRange worldYRange, int[] precomputedSurfaceHeights, IrisRange overrideVerticalRange) {
        CaveFluidSupportPlan fluidSupportPlan = new CaveFluidSupportPlan();
        int carved = carve(new CaveCarveRequest(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty,
                worldYRange, precomputedSurfaceHeights, null, null, overrideVerticalRange, fluidSupportPlan));
        fluidSupportPlan.resolve(writer.acquireChunk(chunkX, chunkZ));
        return carved;
    }

    int carve(MantleWriter writer, int chunkX, int chunkZ, double[] columnWeights, double minWeight, double thresholdPenalty,
              IrisRange worldYRange, int[] precomputedSurfaceHeights, long[] surfaceFluidBoundaries, int[] columnCeilings,
              IrisRange overrideVerticalRange, CaveFluidSupportPlan fluidSupportPlan) {
        return carve(new CaveCarveRequest(writer, chunkX, chunkZ, columnWeights, minWeight, thresholdPenalty,
                worldYRange, precomputedSurfaceHeights, surfaceFluidBoundaries, columnCeilings, overrideVerticalRange,
                fluidSupportPlan));
    }

    private int carve(CaveCarveRequest request) {
        PrecisionStopwatch applyStopwatch = PrecisionStopwatch.start();
        boolean nested = carving.get();
        CaveCarveScratch previousScratch = scratchCache.get();
        if (nested) {
            scratchCache.set(new CaveCarveScratch());
        }
        carving.set(true);
        try {
            CaveCarveScratch scratch = scratchCache.get();
            if (!columnPlanner.plan(scratch, request)) {
                return 0;
            }
            return carvePlanned(scratch);
        } finally {
            scratchCache.get().releaseReferences();
            carving.set(nested);
            if (nested) {
                scratchCache.set(previousScratch);
            }
            engine.getMetrics().getCarveApply().put(applyStopwatch.getMilliseconds());
        }
    }

    private int carvePlanned(CaveCarveScratch scratch) {
        int sampleStep = Math.max(1, profile.getSampleStep());
        return switch (CaveSamplingMode.of(sampleStep, profile.isAdaptiveSampling())) {
            case EXACT -> planePass.carve(scratch, CavePlaneSampling.EXACT);
            case ADAPTIVE -> carveAdaptive(scratch);
            case LATTICE -> carveLattice(scratch, sampleStep);
        };
    }

    private int carveAdaptive(CaveCarveScratch scratch) {
        CavePlaneSampling sampling = CavePlaneSampling.adaptive(profile.getAdaptiveSampleStep(), profile.getAdaptiveThresholdMargin());
        if (usesCellKernel(sampling)) {
            return cellPass.carve(scratch);
        }
        return planePass.carve(scratch, sampling);
    }

    private boolean usesCellKernel(CavePlaneSampling sampling) {
        return sampling.step() == CavePlaneClassifier.DEEP_SAMPLE_STEP
                && verticalDensityStep == 1
                && field.fixedStyles
                && (warped || !field.hasModules());
    }

    private int carveLattice(CaveCarveScratch scratch, int sampleStep) {
        int carved = latticePass.carve(scratch, sampleStep);
        if (carved != 0) {
            return carved;
        }
        return fallbackPass.carve(scratch, sampleStep);
    }

    CaveDensityField densityField() {
        return field;
    }

    CaveDensitySampler densitySampler() {
        return sampler;
    }

    CaveLatticeCache latticeCache() {
        return latticeCache;
    }

    CavePlaneClassifier planes() {
        return planes;
    }

    CaveMatterResolver matter() {
        return matter;
    }

    CaveColumnPlanner columnPlanner() {
        return columnPlanner;
    }

    Engine engine() {
        return engine;
    }

    IrisCaveProfile profile() {
        return profile;
    }
}
