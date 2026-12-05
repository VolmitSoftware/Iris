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
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.chunk.ColumnExtent;
import art.arcane.iris.generation.decoration.DepositRandom;
import art.arcane.iris.generation.decoration.IrisDepositBiomeScope;
import art.arcane.iris.generation.decoration.IrisDepositGenerator;
import art.arcane.iris.generation.decoration.IrisDepositHeightDistribution;
import art.arcane.iris.generation.decoration.IrisDepositPlacementScope;
import art.arcane.iris.generation.decoration.IrisDepositVariant;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.spi.FailurePropagation;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.volmlib.util.data.HeightMap;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.geometry.VectorMap;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class IrisDepositModifier extends EngineAssignedModifier<NativeBlockState> {
    private static final int PREPARATION_TASKS = 4;
    private static final int MINIMUM_TASK_ATTEMPTS = 96;

    private final RNG rng;
    private volatile PackScan packScan;

    public IrisDepositModifier(Engine engine) {
        super(engine, "Deposit");
        rng = new RNG(getEngine().getSeedManager().getDeposit());
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        generateDeposits(output, Math.floorDiv(x, 16), Math.floorDiv(z, 16), multicore, context);
        getEngine().getMetrics().getDeposit().put(stopwatch.getMilliseconds());
    }

    public void generateDeposits(Hunk<NativeBlockState> terrain, int x, int z, boolean multicore, ChunkContext context) {
        List<IrisDepositGenerator> generators = depositGenerators(context);
        if (generators.isEmpty()) {
            return;
        }

        BurstExecutor burst = burst().burst(multicore);
        long seed = x * 341873128712L + z * 132897987541L;
        int highestSurface = highestTerrainSurface(x, z, null, context);
        IrisEngine generationEngine = getEngine() instanceof IrisEngine irisEngine
                && irisEngine.hasGenerationRuntimeScope() ? irisEngine : null;
        MantleChunk<Matter> chunk = getEngine().getMantle().getMantle().useChunk(x, z);
        PreparationContext preparation = null;
        Throwable callerFailure = null;
        try {
            List<DepositPlan> plans = planDeposits(generators, terrain, x, z, seed, highestSurface, context);
            int attempts = totalAttempts(plans);
            if (attempts == 0) {
                return;
            }
            int tasks = multicore
                    ? Math.max(1, Math.min(PREPARATION_TASKS, Math.ceilDiv(attempts, MINIMUM_TASK_ATTEMPTS)))
                    : 1;
            int attemptsPerTask = Math.ceilDiv(attempts, tasks);
            preparation = new PreparationContext(context, generationEngine,
                    generationEngine == null ? null : generationEngine.captureGenerationRuntimeBinding(), new Throwable[tasks]);
            PreparedDeposit[][] prepared = new PreparedDeposit[tasks][];
            for (int task = 0; task < tasks; task++) {
                int first = task * attemptsPerTask;
                int last = Math.min(attempts, first + attemptsPerTask);
                if (first >= last) {
                    break;
                }
                int index = task;
                burst.queue(scopedDepositTask(
                        () -> prepared[index] = prepareSlice(plans, first, last, x, z, context, highestSurface),
                        preparation, index));
            }
            burst.complete();
            Throwable failure = preparation.takeFailure(null);
            if (failure != null) {
                throw FailurePropagation.unchecked(failure, checked -> new IllegalStateException("Deposit preparation failed", checked));
            }
            placePrepared(prepared, chunk, terrain, x, z, context);
        } catch (Throwable failure) {
            callerFailure = failure;
            throw failure;
        } finally {
            // complete() must run before release() even when queueing throws — already
            // submitted burst tasks must never write into a released chunk.
            try {
                burst.complete();
                if (callerFailure != null && preparation != null) {
                    preparation.takeFailure(callerFailure);
                }
            } finally {
                chunk.release();
            }
        }
    }

    private List<IrisDepositGenerator> depositGenerators(ChunkContext context) {
        IrisRegion region = context.getRegion().get(7, 7);
        IrisBiome biome = context.getBiome().get(7, 7);
        List<IrisDepositGenerator> generators = new ArrayList<>(
                getDimension().getDeposits().size() + region.getDeposits().size() + biome.getDeposits().size());
        generators.addAll(getDimension().getDeposits());
        generators.addAll(region.getDeposits());
        generators.addAll(biome.getDeposits());
        return generators;
    }

    /**
     * Rolls each generator's plan for the chunk and keeps the ones that can place a clump somewhere in it.
     */
    private List<DepositPlan> planDeposits(List<IrisDepositGenerator> generators, Hunk<NativeBlockState> terrain, int x, int z,
                                           long seed, int highestSurface, ChunkContext context) {
        List<DepositPlan> plans = new ArrayList<>(generators.size());
        AboveTerrainHosts aboveTerrainHosts = new AboveTerrainHosts(terrain, context);
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        for (int i = 0; i < generators.size(); i++) {
            try {
                DepositPlan plan = plan(generators.get(i), rng.nextParallelRNG(seed * (i + 1L)), context, runtime);
                if (plan.attempts() == 0 || footprintsMissTerrain(plan, highestSurface)
                        || plan.generator().getPlacementScope() == IrisDepositPlacementScope.ABOVE_TERRAIN
                        && !aboveTerrainHosts.present(plan.generator().getSurfaceClearance())) {
                    continue;
                }
                plans.add(plan);
            } catch (Exception e) {
                GenerationFailures.skipPlacement(e, "deposit", String.valueOf(generators.get(i).getPalette()), x << 4, -1, z << 4, "none");
            }
        }
        return plans;
    }

    private static int totalAttempts(List<DepositPlan> plans) {
        int attempts = 0;
        for (DepositPlan plan : plans) {
            attempts += plan.attempts();
        }
        return attempts;
    }

    private void placePrepared(PreparedDeposit[][] prepared, MantleChunk<Matter> chunk, Hunk<NativeBlockState> terrain,
                               int x, int z, ChunkContext context) {
        try (IrisContext.Scope chunkScope = IrisContext.open(getEngine(), context.getGenerationSessionId(), context)) {
            for (PreparedDeposit[] slice : prepared) {
                if (slice == null) {
                    continue;
                }
                for (PreparedDeposit deposit : slice) {
                    place(deposit, chunk, terrain, x, z, null, context);
                }
            }
        }
    }

    private PreparedDeposit[] prepareSlice(List<DepositPlan> plans, int first, int last, int cx, int cz,
                                           ChunkContext context, int highestSurface) {
        List<PreparedDeposit> deposits = new ArrayList<>();
        int offset = 0;
        for (DepositPlan plan : plans) {
            int start = Math.max(first, offset);
            int end = Math.min(last, offset + plan.attempts());
            if (start < end) {
                deposits.add(prepare(plan, start - offset, end - offset, cx, cz, null, context, highestSurface));
            }
            offset += plan.attempts();
            if (offset >= last) {
                break;
            }
        }
        return deposits.toArray(new PreparedDeposit[0]);
    }

    private Runnable scopedDepositTask(Runnable task, PreparationContext preparation, int index) {
        return () -> {
            try (IrisEngine.GenerationRuntimeScope runtimeScope = preparation.engine() == null
                    ? null : preparation.engine().openGenerationRuntimeScope(preparation.binding());
                 IrisContext.Scope chunkScope = IrisContext.open(getEngine(), preparation.chunk().getGenerationSessionId(), preparation.chunk())) {
                task.run();
            } catch (Throwable failure) {
                preparation.failures()[index] = failure;
            }
        };
    }

    public void generate(IrisDepositGenerator k, MantleChunk<Matter> chunk, Hunk<NativeBlockState> data, RNG rng, int cx, int cz, boolean safe, ChunkContext context) {
        generate(k, chunk, data, rng, cx, cz, safe, null, context);
    }

    public void generate(IrisDepositGenerator k, MantleChunk<Matter> chunk, Hunk<NativeBlockState> data, RNG rng, int cx, int cz, boolean safe, HeightMap heightMap, ChunkContext context) {
        DepositPlan plan = plan(k, rng, context, PackRuntime.of(getEngine(), getData()));
        if (plan.attempts() == 0) {
            return;
        }
        place(prepare(plan, 0, plan.attempts(), cx, cz, heightMap, context, Integer.MIN_VALUE), chunk, data, cx, cz, heightMap, context);
    }

    private boolean footprintsMissTerrain(DepositPlan plan, int highestSurface) {
        IrisDepositGenerator generator = plan.generator();
        if (highestSurface == Integer.MIN_VALUE
                || generator.getPlacementScope() != IrisDepositPlacementScope.TERRAIN
                || !generator.usesClumpFootprints(getData())
                || plan.ore() && packScan().oreScaling()) {
            return false;
        }
        int minimum = generator.getHeightDistribution() == IrisDepositHeightDistribution.CLIPPED_UNIFORM
                ? Math.max(0, generator.getMinHeight())
                : generator.getMinHeight();
        long lowest = (long) minimum + IrisDepositGenerator.lowestFootprintOffset(generator.getMaxSize());
        return lowest > (long) highestSurface - Math.max(0, generator.getSurfaceClearance());
    }

    private DepositPlan plan(IrisDepositGenerator generator, RNG rng, ChunkContext context, PackRuntime runtime) {
        if (generator.getSpawnChance() < rng.d()) {
            return new DepositPlan(generator, runtime, rng.getSeed(), false, 0);
        }
        boolean ore = generator.isOre(getData());
        int attempts = rng.i(generator.getMinPerChunk(), generator.getMaxPerChunk() + 1);
        return new DepositPlan(generator, runtime, rng.getSeed(), ore,
                attempts == 0 || surfaceBiomeMayMatch(generator, context) ? attempts : 0);
    }

    /**
     * A surface-scoped biome filter reads the surface biome of the clump's own column, so when no column of the
     * chunk passes it every clump is rejected at that check. Each clump draws from its own seeded RNG, so skipping
     * them all up front changes nothing else.
     */
    private static boolean surfaceBiomeMayMatch(IrisDepositGenerator generator, ChunkContext context) {
        if (generator.getBiomeScope() != IrisDepositBiomeScope.SURFACE
                || (generator.getIncludedBiomes() == null || generator.getIncludedBiomes().isEmpty())
                && (generator.getExcludedBiomes() == null || generator.getExcludedBiomes().isEmpty())) {
            return true;
        }
        IrisBiome checked = null;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                IrisBiome surface = context.getBiome().get(x, z);
                if (surface == checked) {
                    continue;
                }
                if (generator.matchesBiome(surface, null)) {
                    return true;
                }
                checked = surface;
            }
        }
        return false;
    }

    private PreparedDeposit prepare(DepositPlan plan, int first, int limit, int cx, int cz, HeightMap heightMap,
                                    ChunkContext context, int highestSurface) {
        return new DepositPreparation(plan, cx, cz, heightMap, context, highestSurface).prepare(first, limit);
    }

    private void place(PreparedDeposit deposit, MantleChunk<Matter> chunk, Hunk<NativeBlockState> data,
                       int cx, int cz, HeightMap heightMap, ChunkContext context) {
        if (deposit.clumps().isEmpty()) {
            return;
        }
        ClumpPlacement placement = new ClumpPlacement(deposit.generator(), deposit.ore(), chunk, data, cx, cz, heightMap,
                context, depositVariantsPossible());
        for (PreparedClump prepared : deposit.clumps()) {
            int x = prepared.x();
            int y = prepared.y();
            int z = prepared.z();
            RNG rng = prepared.rng();
            try {
                IrisDepositGenerator.ClumpCells cells = prepared.cells();
                if (cells != null) {
                    for (int cell = 0; cell < cells.size(); cell++) {
                        placement.place(cells.x(cell) + x, cells.y(cell) + y, cells.z(cell) + z, cells.block(cell), rng);
                    }
                    continue;
                }
                VectorMap<NativeBlockState>.Cursor cursor = prepared.object().getBlocks().cursor();
                while (cursor.next()) {
                    IrisBlockVector j = cursor.key();
                    placement.place(j.getBlockX() + x, j.getBlockY() + y, j.getBlockZ() + z, cursor.value(), rng);
                }
            } catch (Exception e) {
                GenerationFailures.skipPlacement(e, "deposit", String.valueOf(deposit.generator().getPalette()), (cx << 4) + x, y, (cz << 4) + z, "none");
            }
        }
    }

    private int getDepositTerrainSurface(
            int cx, int cz, int localX, int localZ, HeightMap heightMap,
            ChunkContext context) {
        return heightMap != null
                ? heightMap.getHeight((cx << 4) + localX, (cz << 4) + localZ)
                : context.getRoundedHeight(localX, localZ);
    }

    /**
     * The highest terrain surface in the chunk. A TERRAIN-scoped clump whose lowest block sits above it, less the
     * generator's clearance, would have every block rejected by {@link #placementSurfaceAllows}.
     */
    private int highestTerrainSurface(int cx, int cz, HeightMap heightMap, ChunkContext context) {
        int highest = Integer.MIN_VALUE;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                highest = Math.max(highest, getDepositTerrainSurface(cx, cz, x, z, heightMap, context));
            }
        }
        return highest;
    }

    static int depositSurfaceLimit(int surfaceY) {
        return depositSurfaceLimit(surfaceY, 7);
    }

    static int depositSurfaceLimit(int surfaceY, int surfaceClearance) {
        return surfaceY - Math.max(0, surfaceClearance);
    }

    static boolean placementSurfaceAllows(
            IrisDepositPlacementScope scope, int candidateY, int surfaceY, int surfaceClearance) {
        int clearance = Math.max(0, surfaceClearance);
        return switch (scope) {
            case ABOVE_TERRAIN -> candidateY > surfaceY + clearance;
            case FULL_HEIGHT -> true;
            case TERRAIN -> candidateY <= surfaceY - clearance;
        };
    }

    static int absoluteWorldY(int minHeight, int localY) {
        return minHeight + localY;
    }

    private static boolean protectedHydrology(MantleChunk<Matter> chunk, int x, int y, int z) {
        return chunk.get(x, y, z, HydrologyCaveCell.class) instanceof HydrologyCaveCell;
    }

    static boolean canReplaceDepositTarget(NativeBlockState state) {
        return state != null && !state.isAir() && !state.isFluid();
    }

    static boolean canReplaceDepositHost(
            IrisDepositGenerator generator, NativeBlockState state,
            IrisBiome surfaceBiome, boolean terrainSurface) {
        if (terrainSurface && generator.hasSurfaceReplaceableBlocks(surfaceBiome)) {
            return generator.canReplaceSurface(state, surfaceBiome);
        }
        return generator.canReplace(state);
    }

    static int sampleHeight(
            IrisDepositHeightDistribution distribution, RNG rng,
            int configuredMinimum, int configuredMaximum, int clippedMaximum) {
        int minimum = distribution == IrisDepositHeightDistribution.CLIPPED_UNIFORM
                ? Math.max(0, configuredMinimum)
                : configuredMinimum;
        int maximum = distribution == IrisDepositHeightDistribution.CLIPPED_UNIFORM
                ? Math.min(clippedMaximum, configuredMaximum)
                : configuredMaximum;
        if (minimum > maximum) {
            return Integer.MIN_VALUE;
        }
        if (minimum == maximum) {
            return minimum;
        }
        if (distribution != IrisDepositHeightDistribution.TRIANGLE) {
            return minimum + rng.nextInt(maximum - minimum + 1);
        }

        int span = maximum - minimum;
        int lowerHalf = span / 2;
        int upperHalf = span - lowerHalf;
        return minimum + rng.nextInt(upperHalf + 1) + rng.nextInt(lowerHalf + 1);
    }

    static boolean shouldDiscardExposed(double chance, double sample, boolean adjacentToAir) {
        return adjacentToAir && chance > 0D && sample < Math.min(1D, chance);
    }

    static boolean isTerrainSurface(
            Hunk<NativeBlockState> data, int x, int y, int z, int columnSurface) {
        return y == columnSurface
                || isExteriorAirAt(data, x - 1, y, z)
                || isExteriorAirAt(data, x + 1, y, z)
                || isExteriorAirAt(data, x, y - 1, z)
                || isExteriorAirAt(data, x, y + 1, z)
                || isExteriorAirAt(data, x, y, z - 1)
                || isExteriorAirAt(data, x, y, z + 1);
    }

    static boolean isAdjacentToAir(Hunk<NativeBlockState> data, int x, int y, int z) {
        return isAirAt(data, x - 1, y, z)
                || isAirAt(data, x + 1, y, z)
                || isAirAt(data, x, y - 1, z)
                || isAirAt(data, x, y + 1, z)
                || isAirAt(data, x, y, z - 1)
                || isAirAt(data, x, y, z + 1);
    }

    private static boolean isAirAt(Hunk<NativeBlockState> data, int x, int y, int z) {
        if (x < 0 || x >= data.getWidth()
                || y < 0 || y >= data.getHeight()
                || z < 0 || z >= data.getDepth()) {
            return false;
        }
        NativeBlockState state = data.getRaw(x, y, z);
        return state == null || state.isAir();
    }

    private static boolean isExteriorAirAt(Hunk<NativeBlockState> data, int x, int y, int z) {
        if (x < 0 || x >= data.getWidth()
                || y < 0 || y >= data.getHeight()
                || z < 0 || z >= data.getDepth()) {
            return false;
        }
        NativeBlockState state = data.getRaw(x, y, z);
        return state == null
                || (state.isAir()
                        && !"minecraft:cave_air".equals(IrisProceduralBlocks.materialKey(state)));
    }

    static boolean passesOreFrequency(double multiplier, double sample) {
        return multiplier >= 1D || sample < Math.max(0D, multiplier);
    }

    static int clampDepositCenter(int center, int dimension, int limit) {
        int minimum = dimension / 2;
        int maximum = (int) (limit - dimension / 2D);
        return Math.max(minimum, Math.min(center, maximum));
    }

    /**
     * The per-block variant lookup resolves a cave biome for every placed ore, but it can only ever match when
     * some biome, region or the dimension of the loaded pack declares variants. Anything the scan cannot
     * enumerate (stacked dimensions, unreadable loaders) keeps the lookup.
     */
    private boolean depositVariantsPossible() {
        return packScan().variants();
    }

    private PackScan packScan() {
        IrisData data = getData();
        PackScan scan = packScan;
        if (scan == null || scan.data() != data) {
            scan = scanPack(data);
            packScan = scan;
        }
        return scan;
    }

    private PackScan scanPack(IrisData data) {
        IrisDimension dimension = getDimension();
        if (data == null || dimension == null || getEngine().getDimensionStackContext() != null) {
            return new PackScan(data, true, true);
        }
        Boolean regionVariants = anyLoaded(data.getRegionLoader(), region -> declaresVariants(region.getDepositVariants()));
        Boolean biomeVariants = anyLoaded(data.getBiomeLoader(), biome -> declaresVariants(biome.getDepositVariants()));
        Boolean oreScaling = anyLoaded(data.getBiomeLoader(), IrisDepositModifier::scalesOreDeposits);
        boolean variants = declaresVariants(dimension.getDepositVariants())
                || regionVariants == null || regionVariants || biomeVariants == null || biomeVariants;
        return new PackScan(data, variants, oreScaling == null || oreScaling);
    }

    private static boolean declaresVariants(List<IrisDepositVariant> declared) {
        return declared == null || !declared.isEmpty();
    }

    private static boolean scalesOreDeposits(IrisBiome biome) {
        return biome.getOreDepositFrequencyMultiplier() < 1D || biome.getOreDepositSizeMultiplier() != 1D;
    }

    private static <T extends IrisRegistrant> Boolean anyLoaded(ResourceLoader<T> loader, Predicate<T> test) {
        String[] keys = loader == null ? null : loader.getPossibleKeys();
        if (keys == null) {
            return null;
        }
        for (String key : keys) {
            T loaded = loader.load(key);
            if (loaded != null && test.test(loaded)) {
                return true;
            }
        }
        return false;
    }

    private NativeBlockState resolveDepositVariant(int cx, int cz, int nx, int localY, int nz, NativeBlockState ore, IrisDimension dimension, ChunkContext context, IrisDimensionCarvingResolver.State carvingState) {
        int worldX = (cx << 4) + nx;
        int worldZ = (cz << 4) + nz;
        int worldY = absoluteWorldY(getEngine().getMinHeight(), localY);

        IrisBiome biome = getEngine().getCaveBiome(worldX, localY, worldZ, carvingState);
        if (biome != null) {
            NativeBlockState match = matchDepositVariant(biome.getDepositVariants(), ore, worldY);
            if (match != null) {
                return match;
            }
        }

        IrisRegion region = context.getRegion().get(nx, nz);
        if (region != null) {
            NativeBlockState match = matchDepositVariant(region.getDepositVariants(), ore, worldY);
            if (match != null) {
                return match;
            }
        }

        if (dimension != null) {
            NativeBlockState match = matchDepositVariant(dimension.getDepositVariants(), ore, worldY);
            if (match != null) {
                return match;
            }
        }

        return null;
    }

    private NativeBlockState matchDepositVariant(java.util.List<IrisDepositVariant> variants, NativeBlockState ore, int y) {
        if (variants == null || variants.isEmpty()) {
            return null;
        }

        for (IrisDepositVariant variant : variants) {
            if (y < variant.getMinHeight() || y > variant.getMaxHeight()) {
                continue;
            }

            NativeBlockState swapped = variant.remapOrNull(ore, getData());
            if (swapped != null) {
                return swapped;
            }
        }

        return null;
    }

    static long clumpSeed(long seed, int attempt) {
        long mixed = seed + 0x9e3779b97f4a7c15L * (attempt + 1L);
        mixed = (mixed ^ (mixed >>> 30)) * 0xbf58476d1ce4e5b9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
        return mixed ^ (mixed >>> 31);
    }

    private record PreparationContext(ChunkContext chunk, IrisEngine engine, IrisEngine.GenerationRuntimeBinding binding,
                                      Throwable[] failures) {
        private Throwable takeFailure(Throwable primary) {
            for (int i = 0; i < failures.length; i++) {
                Throwable failure = failures[i];
                failures[i] = null;
                if (failure == null || failure == primary) {
                    continue;
                }
                if (primary == null) {
                    primary = failure;
                } else if (!isSuppressed(primary, failure)) {
                    primary.addSuppressed(failure);
                }
            }
            return primary;
        }

        private boolean isSuppressed(Throwable primary, Throwable failure) {
            for (Throwable suppressed : primary.getSuppressed()) {
                if (suppressed == failure) {
                    return true;
                }
            }
            return false;
        }
    }

    private record DepositPlan(IrisDepositGenerator generator, PackRuntime runtime, long seed, boolean ore, int attempts) {
    }

    private static final class HostStates {
        private static final int SLOTS = 32;
        private static final byte BEDROCK_KNOWN = 1;
        private static final byte BEDROCK = 2;
        private static final byte REPLACEABLE_KNOWN = 4;
        private static final byte REPLACEABLE = 8;
        private static final byte TARGET_KNOWN = 16;
        private static final byte TARGET = 32;

        private final IrisDepositGenerator generator;
        private final NativeBlockState[] states = new NativeBlockState[SLOTS];
        private final byte[] flags = new byte[SLOTS];

        private HostStates(IrisDepositGenerator generator) {
            this.generator = generator;
        }

        private boolean target(NativeBlockState state) {
            int slot = slot(state);
            byte known = flags[slot];
            if ((known & TARGET_KNOWN) == 0) {
                boolean target = canReplaceDepositTarget(state);
                known = (byte) (known | TARGET_KNOWN | (target ? TARGET : 0));
                flags[slot] = known;
            }
            return (known & TARGET) != 0;
        }

        private boolean bedrock(NativeBlockState state) {
            int slot = slot(state);
            byte known = flags[slot];
            if ((known & BEDROCK_KNOWN) == 0) {
                boolean bedrock = IrisProceduralBlocks.materialKey(state).equals("minecraft:bedrock");
                known = (byte) (known | BEDROCK_KNOWN | (bedrock ? BEDROCK : 0));
                flags[slot] = known;
            }
            return (known & BEDROCK) != 0;
        }

        private boolean replaceable(NativeBlockState state) {
            int slot = slot(state);
            byte known = flags[slot];
            if ((known & REPLACEABLE_KNOWN) == 0) {
                boolean replaceable = generator.canReplace(state);
                known = (byte) (known | REPLACEABLE_KNOWN | (replaceable ? REPLACEABLE : 0));
                flags[slot] = known;
            }
            return (known & REPLACEABLE) != 0;
        }

        private int slot(NativeBlockState state) {
            int slot = System.identityHashCode(state) & (SLOTS - 1);
            if (states[slot] != state) {
                states[slot] = state;
                flags[slot] = 0;
            }
            return slot;
        }
    }

    private static final class AboveTerrainHosts {
        private final Hunk<NativeBlockState> terrain;
        private final ChunkContext context;
        private int scannedClearance = -1;
        private boolean present;

        private AboveTerrainHosts(Hunk<NativeBlockState> terrain, ChunkContext context) {
            this.terrain = terrain;
            this.context = context;
        }

        private boolean present(int surfaceClearance) {
            int clearance = Math.max(0, surfaceClearance);
            if (clearance != scannedClearance) {
                present = scan(clearance);
                scannedClearance = clearance;
            }
            return present;
        }

        private boolean scan(int clearance) {
            int height = terrain.getHeight();
            for (int z = 0; z < terrain.getDepth(); z++) {
                for (int x = 0; x < terrain.getWidth(); x++) {
                    long floor = Math.max(-1L, (long) context.getRoundedHeight(x, z) + clearance);
                    for (int y = Math.min(height - 1, ColumnExtent.highestStoredY(terrain, x, z)); y > floor; y--) {
                        if (canReplaceDepositTarget(terrain.get(x, y, z))) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    private record PackScan(IrisData data, boolean variants, boolean oreScaling) {
    }

    private record PreparedDeposit(IrisDepositGenerator generator, boolean ore, List<PreparedClump> clumps) {
    }

    private record PreparedClump(IrisObject object, IrisDepositGenerator.ClumpCells cells, int x, int y, int z, RNG rng) {
    }

    private record ClumpCandidate(int x, int y, int z, IrisObject clump) {
    }

    /**
     * Prepares the clumps of one deposit plan for one chunk: each clump draws its centre, height, biome check and
     * ore scaling from its own seeded random.
     */
    private final class DepositPreparation {
        private static final int NO_TERRAIN_LIMIT = Integer.MAX_VALUE;

        private final DepositPlan plan;
        private final IrisDepositGenerator generator;
        private final boolean scalable;
        private final boolean needsCaveBiome;
        private final IrisDimensionCarvingResolver.State carvingState;
        private final boolean terrainScoped;
        private final boolean clippedHeight;
        private final int engineHeight;
        private final int chunkX;
        private final int chunkZ;
        private final HeightMap heightMap;
        private final ChunkContext context;
        private final int highestSurface;

        private DepositPreparation(DepositPlan plan, int chunkX, int chunkZ, HeightMap heightMap, ChunkContext context,
                                   int highestSurface) {
            this.plan = plan;
            this.generator = plan.generator();
            this.scalable = plan.ore() && packScan().oreScaling();
            this.needsCaveBiome = scalable || generator.usesCaveBiomeFilter();
            this.carvingState = needsCaveBiome ? new IrisDimensionCarvingResolver.State() : null;
            this.terrainScoped = generator.getPlacementScope() == IrisDepositPlacementScope.TERRAIN;
            this.clippedHeight = generator.getHeightDistribution() == IrisDepositHeightDistribution.CLIPPED_UNIFORM;
            this.engineHeight = getEngine().getHeight();
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.heightMap = heightMap;
            this.context = context;
            this.highestSurface = highestSurface;
        }

        private PreparedDeposit prepare(int first, int limit) {
            List<PreparedClump> clumps = new ArrayList<>(limit - first);
            for (int index = first; index < limit; index++) {
                try {
                    PreparedClump prepared = prepareClump(index);
                    if (prepared != null) {
                        clumps.add(prepared);
                    }
                } catch (Exception e) {
                    GenerationFailures.skipPlacement(e, "deposit", String.valueOf(generator.getPalette()), (chunkX << 4) + 8, -1, (chunkZ << 4) + 8, "none");
                }
            }
            return new PreparedDeposit(generator, plan.ore(), clumps);
        }

        private PreparedClump prepareClump(int index) {
            DepositRandom clumpRng = new DepositRandom(clumpSeed(plan.seed(), index));
            if (generator.getPerClumpSpawnChance() < clumpRng.d()) {
                return null;
            }

            IrisDepositGenerator.ClumpFootprint footprint = generator.sampleClumpFootprint(clumpRng, getData());
            if (footprint != null && footprint.empty() && !scalable) {
                return null;
            }
            IrisObject clump = footprint == null ? generator.getClump(plan.runtime(), clumpRng) : null;
            ClumpCandidate candidate = placeCandidate(clumpRng, footprint == null ? clump.getW() : footprint.width(), clump);
            if (candidate == null) {
                return null;
            }

            int terrainLimit = footprintTerrainLimit(footprint);
            if (!scalable && footprintAboveTerrain(footprint, terrainLimit, candidate.y())) {
                return null;
            }
            candidate = acceptedByBiome(candidate, clumpRng);
            if (candidate == null) {
                return null;
            }

            if (candidate.clump() != null) {
                return new PreparedClump(candidate.clump(), null, candidate.x(), candidate.y(), candidate.z(), clumpRng);
            }
            if (footprint.empty() || footprintAboveTerrain(footprint, terrainLimit, candidate.y())) {
                return null;
            }
            return new PreparedClump(null, footprint.cells(), candidate.x(), candidate.y(), candidate.z(), clumpRng);
        }

        /**
         * Draws the clump centre and height, or returns null when no height in the column fits the generator.
         */
        private ClumpCandidate placeCandidate(DepositRandom clumpRng, int width, IrisObject clump) {
            int min = width / 2;
            int max = (int) (16D - width / 2D);
            if (min > max || min < 0 || max > 15) {
                min = 6;
                max = 9;
            }

            int x = clumpRng.i(min, max + 1);
            int z = clumpRng.i(min, max + 1);
            int terrainSurface = getDepositTerrainSurface(chunkX, chunkZ, x, z, heightMap, context);
            int height = terrainScoped
                    ? depositSurfaceLimit(terrainSurface, generator.getSurfaceClearance())
                    : engineHeight - 1;
            if (height < 0) {
                return null;
            }

            int y = sampleHeight(
                    generator.getHeightDistribution(), clumpRng, generator.getMinHeight(), generator.getMaxHeight(),
                    Math.min(height, engineHeight - 1));
            if (y == Integer.MIN_VALUE || clippedHeight && y > height - 2) {
                return null;
            }
            return new ClumpCandidate(x, y, z, clump);
        }

        /**
         * The highest Y a terrain-scoped footprint may reach, or {@link #NO_TERRAIN_LIMIT} when the clump is not
         * limited by the chunk's highest surface.
         */
        private int footprintTerrainLimit(IrisDepositGenerator.ClumpFootprint footprint) {
            if (footprint == null || !terrainScoped || footprint.empty()) {
                return NO_TERRAIN_LIMIT;
            }
            int highest = highestSurface == Integer.MIN_VALUE
                    ? highestTerrainSurface(chunkX, chunkZ, heightMap, context)
                    : highestSurface;
            return highest - Math.max(0, generator.getSurfaceClearance());
        }

        private static boolean footprintAboveTerrain(IrisDepositGenerator.ClumpFootprint footprint, int terrainLimit, int y) {
            return terrainLimit != NO_TERRAIN_LIMIT && y + footprint.minY() > terrainLimit;
        }

        /**
         * Checks the surface and deposit biomes, then applies the deposit biome's ore scaling, or returns null when
         * either rejects the clump.
         */
        private ClumpCandidate acceptedByBiome(ClumpCandidate candidate, DepositRandom clumpRng) {
            IrisBiome surfaceBiome = context.getBiome().get(candidate.x(), candidate.z());
            IrisBiome depositBiome = needsCaveBiome ? caveBiomeAt(candidate) : null;
            if (!generator.matchesBiome(surfaceBiome, depositBiome)) {
                return null;
            }
            if (!plan.ore() || depositBiome == null) {
                return candidate;
            }
            return scaledForBiome(candidate, depositBiome, clumpRng);
        }

        private IrisBiome caveBiomeAt(ClumpCandidate candidate) {
            int biomeY = Math.max(0, Math.min(engineHeight - 1, candidate.y()));
            return getEngine().getCaveBiome((chunkX << 4) + candidate.x(), biomeY, (chunkZ << 4) + candidate.z(), carvingState);
        }

        /**
         * Applies the deposit biome's ore frequency and size, or returns null when the frequency rejects the clump.
         */
        private ClumpCandidate scaledForBiome(ClumpCandidate candidate, IrisBiome depositBiome, DepositRandom clumpRng) {
            double frequencyMultiplier = depositBiome.getOreDepositFrequencyMultiplier();
            if (frequencyMultiplier < 1D && !passesOreFrequency(frequencyMultiplier, clumpRng.d())) {
                return null;
            }

            double sizeMultiplier = depositBiome.getOreDepositSizeMultiplier();
            if (sizeMultiplier == 1D) {
                return candidate;
            }
            IrisObject scaledClump = generator.getClump(plan.runtime(), clumpRng, sizeMultiplier);
            int scaledDimension = scaledClump.getW();
            int x = clampDepositCenter(candidate.x(), scaledDimension, 16);
            int y = clippedHeight ? clampDepositCenter(candidate.y(), scaledDimension, engineHeight) : candidate.y();
            int z = clampDepositCenter(candidate.z(), scaledDimension, 16);
            return new ClumpCandidate(x, y, z, scaledClump);
        }
    }

    private final class ClumpPlacement {
        private final IrisDepositGenerator generator;
        private final boolean ore;
        private final MantleChunk<Matter> chunk;
        private final Hunk<NativeBlockState> data;
        private final int chunkX;
        private final int chunkZ;
        private final HeightMap heightMap;
        private final ChunkContext context;
        private final boolean variants;
        private final IrisDimension dimension;
        private IrisDimensionCarvingResolver.State carvingState;
        private final IrisDepositPlacementScope scope;
        private final int surfaceClearance;
        private final double discardChance;
        private final int height;
        private final boolean replaceBedrock;
        private final HostStates hosts;

        private ClumpPlacement(IrisDepositGenerator generator, boolean ore, MantleChunk<Matter> chunk,
                               Hunk<NativeBlockState> data, int chunkX, int chunkZ, HeightMap heightMap,
                               ChunkContext context, boolean variants) {
            this.generator = generator;
            this.ore = ore;
            this.chunk = chunk;
            this.data = data;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.heightMap = heightMap;
            this.context = context;
            this.variants = variants;
            this.dimension = getDimension();
            this.scope = generator.getPlacementScope();
            this.surfaceClearance = generator.getSurfaceClearance();
            this.discardChance = generator.getDiscardChanceOnAirExposure();
            this.height = getEngine().getHeight();
            this.replaceBedrock = generator.isReplaceBedrock();
            this.hosts = new HostStates(generator);
        }

        private IrisDimensionCarvingResolver.State carvingState() {
            IrisDimensionCarvingResolver.State state = carvingState;
            if (state == null) {
                state = new IrisDimensionCarvingResolver.State();
                carvingState = state;
            }
            return state;
        }

        private void place(int nx, int ny, int nz, NativeBlockState block, RNG rng) {
            if (outsideChunk(nx, ny, nz)) {
                return;
            }
            int columnSurface = getDepositTerrainSurface(chunkX, chunkZ, nx, nz, heightMap, context);
            if (!placementSurfaceAllows(scope, ny, columnSurface, surfaceClearance)) {
                return;
            }
            DimensionStackLayout stackLayout = context.getDimensionStackLayout(nx, nz);
            if (stackLayout != null && stackLayout.isHostFeatureProtectedY(ny)) {
                return;
            }
            NativeBlockState current = data.get(nx, ny, nz);
            if (!acceptsHost(current, nx, ny, nz, columnSurface) || discardsExposed(nx, ny, nz, rng)) {
                return;
            }
            writeDeposit(nx, ny, nz, block, current);
        }

        private boolean outsideChunk(int nx, int ny, int nz) {
            return nx > 15 || nx < 0 || ny >= height || ny < 0 || nz < 0 || nz > 15;
        }

        private boolean acceptsHost(NativeBlockState current, int nx, int ny, int nz, int columnSurface) {
            if (current == null || !hosts.target(current)) {
                return false;
            }
            if (!replaceBedrock && hosts.bedrock(current)) {
                return false;
            }
            IrisBiome candidateSurfaceBiome = null;
            boolean exteriorSurface = false;
            if (ore) {
                candidateSurfaceBiome = context.getBiome().get(nx, nz);
                exteriorSurface = generator.hasSurfaceReplaceableBlocks(candidateSurfaceBiome)
                        && isTerrainSurface(data, nx, ny, nz, columnSurface);
            }
            return exteriorSurface
                    ? canReplaceDepositHost(generator, current, candidateSurfaceBiome, true)
                    : hosts.replaceable(current);
        }

        private boolean discardsExposed(int nx, int ny, int nz, RNG rng) {
            if (discardChance <= 0D) {
                return false;
            }
            boolean adjacentToAir = isAdjacentToAir(data, nx, ny, nz);
            return shouldDiscardExposed(discardChance, rng.d(), adjacentToAir);
        }

        private void writeDeposit(int nx, int ny, int nz, NativeBlockState block, NativeBlockState current) {
            if (chunk.get(nx, ny, nz, MatterCavern.class) != null || protectedHydrology(chunk, nx, ny, nz)) {
                return;
            }
            NativeBlockState remapped = variants ? resolveDepositVariant(
                    chunkX, chunkZ, nx, ny, nz, block, dimension, context, carvingState()) : null;
            data.set(nx, ny, nz, remapped != null ? remapped : BlockStates.toDeepSlateOre(current, block));
        }
    }
}
