package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanStore;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.PreparedHydrologyCacheIdentity;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.generation.runtime.IrisWorld;

import java.io.File;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Builds an engine's hydrology runtime: compiles and checks its settings against the fluids the pack names, binds
 * planning to the engine's generation scope and picks where plans are stored.
 */
final class HydrologyRuntimeFactory {
    private static final int KEEP_SCOPES = 2;

    private HydrologyRuntimeFactory() {
    }

    static HydrologyRuntime create(Engine engine, IrisComplex complex) {
        IrisDimension dimension = engine.getDimension();
        IrisHydrology config = dimension.getHydrology();
        if (config == null || !config.isEnabled()) {
            return HydrologyRuntime.DISABLED;
        }
        Objects.requireNonNull(complex, "Hydrology needs the engine's terrain complex");
        HydrologySettings settings = HydrologySettings.compile(config, engine.getSeedManager().getBodies(), dimension.getFluidHeight(), 0,
                engine.getHeight());
        requireBiomeFluids(dimension.getReachableBiomes(engine), settings);
        boolean caveFluidPolicies = requireCaveFluids(dimension, dimension.getAllRegions(engine), dimension.getReachableCaveBiomes(engine), settings)
                && (settings.underground().cavePools().enabled() || settings.underground().caveSprings().enabled());
        if (settings.density() == 0D) {
            return HydrologyRuntime.DISABLED;
        }
        HydrologyBinding binding = binding(engine, complex);
        IrisHydrologyTerrainSource source = new IrisHydrologyTerrainSource(complex, dimension, settings, MultiBurst.hydrology,
                MultiBurst.hydrology.parallelism(), binding);
        HydrologyPlanners planners = HydrologyPlanners.create(settings, source);
        EnginePlatformHooks hooks = engine.getPlatformHooks();
        BooleanSupplier mainThread = hooks::isMainThread;
        HydrologyPlanCache cache = HydrologyPlanCache.create(settings, planners.regions(), planners.windows(), MultiBurst.hydrology, mainThread);
        String dimensionKey = dimension.getLoadKey();
        IrisWorld world = engine.getWorld();
        return new HydrologyRuntime(settings, cache, source::naturalSurface, source, mainThread, System::nanoTime,
                new HydrologyRuntime.EngineWiring(binding, source::stop, identity -> store(world, dimensionKey, settings, identity),
                        caveFluidPolicies));
    }

    private static void requireBiomeFluids(Collection<IrisBiome> biomes, HydrologySettings settings) {
        for (IrisBiome biome : biomes) {
            requireFluid(biome.getHydrologyPolicy(), "biome '" + biome.getLoadKey() + "'", settings);
        }
    }

    static boolean requireCaveFluids(IrisDimension dimension, Collection<IrisRegion> regions, Collection<IrisBiome> caveBiomes,
                                     HydrologySettings settings) {
        boolean named = requireFluid(dimension.getHydrologyPolicy(), "dimension '" + dimension.getLoadKey() + "'", settings);
        for (IrisRegion region : regions) {
            named |= requireFluid(region.getHydrologyPolicy(), "region '" + region.getLoadKey() + "'", settings);
        }
        for (IrisBiome biome : caveBiomes) {
            named |= requireFluid(biome.getHydrologyPolicy(), "biome '" + biome.getLoadKey() + "'", settings);
        }
        return named;
    }

    private static boolean requireFluid(IrisHydrologyPolicy policy, String owner, HydrologySettings settings) {
        String fluid = policy == null ? null : policy.getFluid();
        if (fluid == null) {
            return false;
        }
        settings.requireFillingFluid(fluid, owner + " hydrologyPolicy.fluid");
        return true;
    }

    private static HydrologyBinding binding(Engine engine, IrisComplex complex) {
        if (!(engine instanceof IrisEngine iris)) {
            return HydrologyBinding.UNBOUND;
        }
        return () -> {
            if (iris.getComplex() == complex) {
                return HydrologyBinding.NO_SCOPE;
            }
            IrisEngine.GenerationRuntimeScope runtime = iris.openOwningGenerationRuntimeScope(complex);
            if (runtime == null) {
                return HydrologyBinding.NO_SCOPE;
            }
            IrisContext.Scope context;
            try {
                context = IrisContext.open(iris, iris.getGenerationSessionId(), null);
            } catch (RuntimeException | Error failure) {
                runtime.close();
                throw failure;
            }
            return () -> {
                try {
                    context.close();
                } finally {
                    runtime.close();
                }
            };
        };
    }

    private static HydrologyPlanStore store(IrisWorld world, String dimension, HydrologySettings settings,
                                            PreparedHydrologyCacheIdentity identity) {
        String name = world == null ? "unknown" : world.name();
        File folder = world == null ? null : world.worldFolder();
        if (identity == null || folder == null) {
            IrisLogging.warnOnce("hydrology-plans-in-memory:" + name + ":" + dimension,
                    "Hydrology plans for world %s (%s) stay in memory and are planned again after a restart: %s", name, dimension,
                    folder == null ? "the world has no folder" : "its generation inputs have no stable fingerprint");
            return null;
        }
        Path root = folder.toPath().resolve("iris").resolve("hydrology").resolve(dimension);
        try {
            return new HydrologyPlanStore(root, identity.planScope(settings.seed(), settings.fingerprint()), KEEP_SCOPES, settings);
        } catch (UncheckedIOException failure) {
            IrisLogging.reportError("Hydrology plans for world " + name + " (" + dimension + ") cannot be saved in " + root
                    + "; they stay in memory.", failure);
            return null;
        }
    }
}
