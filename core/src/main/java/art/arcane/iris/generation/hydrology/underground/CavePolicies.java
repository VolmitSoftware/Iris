package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.config.IrisCrevasses;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Resolves hydrology policies to cave settings, once per cave biome and region. */
public final class CavePolicies {
    private final IrisDimension dimension;
    private final CavePolicy.Pools base;
    private final float density;
    private final double crevasseChance;
    private final boolean empty;
    private final boolean planted;
    private final Map<String, IrisBiome> biomes;
    private final Map<String, IrisRegion> regions;
    private final Map<IrisCrevasses, CavePolicy.Crevasses> crevasses;
    private final Map<List<IrisDecorator>, CavePolicy.Plants> plants;
    private final ConcurrentHashMap<Scope, CavePolicy> resolved = new ConcurrentHashMap<>();

    private CavePolicies(IrisDimension dimension, CavePolicy.Pools base, float density, double crevasseChance, boolean empty,
                         Map<String, IrisBiome> biomes, Map<String, IrisRegion> regions, Map<IrisCrevasses, CavePolicy.Crevasses> crevasses,
                         Map<List<IrisDecorator>, CavePolicy.Plants> plants) {
        this.dimension = dimension;
        this.base = base;
        this.density = density;
        this.crevasseChance = crevasseChance;
        this.empty = empty;
        this.planted = plants.values().stream().anyMatch(CavePolicy.Plants::grow);
        this.biomes = biomes;
        this.regions = regions;
        this.crevasses = crevasses;
        this.plants = plants;
    }

    /** Checks every policy a cave can answer to and throws on the first one Iris refuses. */
    public static CavePolicies compile(HydrologySettings settings, IrisDimension dimension, Collection<IrisRegion> regions,
                                       Collection<IrisBiome> caveBiomes, IrisData data) {
        Compiler compiler = new Compiler(settings, dimension, data);
        compiler.add(dimension.getHydrologyPolicy(), "dimension '" + dimension.getLoadKey() + "'");
        for (IrisRegion region : regions) {
            compiler.add(region.getHydrologyPolicy(), "region '" + region.getLoadKey() + "'");
            if (region.getLoadKey() != null) {
                compiler.regions.putIfAbsent(region.getLoadKey(), region);
            }
        }
        for (IrisBiome biome : caveBiomes) {
            compiler.add(biome.getHydrologyPolicy(), "biome '" + biome.getLoadKey() + "'");
            if (biome.getLoadKey() != null) {
                compiler.biomes.putIfAbsent(biome.getLoadKey(), biome);
            }
        }
        return new CavePolicies(dimension, CavePolicy.Pools.of(settings.underground().cavePools()), compiler.density, compiler.crevasseChance,
                compiler.empty, compiler.biomes, compiler.regions, compiler.crevasses, compiler.plants);
    }

    public static CavePolicies none(HydrologySettings settings) {
        CavePolicy.Pools base = CavePolicy.Pools.of(settings.underground().cavePools());
        return new CavePolicies(null, base, base.density(), 0D, true, Map.of(), Map.of(), Map.of(), Map.of());
    }

    /** Every biome a cave of this dimension can hold, children and the biomes named caves paint with included. */
    public static Collection<IrisBiome> caveBiomes(IrisDimension dimension, DataProvider provider) {
        Set<IrisBiome> found = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<IrisBiome> pending = new ArrayDeque<>(dimension.getReachableCaveBiomes(provider));
        List<IrisBiome> reachable = dimension.getReachableBiomes(provider);
        Set<String> painted = new HashSet<>();
        List<CaveHost> hosts = new ArrayList<>(reachable);
        hosts.add(dimension);
        hosts.addAll(dimension.getAllRegions(provider));
        hosts.forEach(host -> painted.addAll(host.getCaveBindings().biomes()));
        reachable.stream().filter(biome -> painted.contains(biome.getLoadKey())).forEach(pending::add);
        while (!pending.isEmpty()) {
            IrisBiome biome = pending.removeFirst();
            if (found.add(biome)) {
                pending.addAll(biome.getRealChildren(provider));
            }
        }
        return found;
    }

    /** Whether any cave of this dimension may crack open, without checking the policies. */
    public static boolean crevasses(IrisDimension dimension, DataProvider provider) {
        return cracks(dimension.getHydrologyPolicy())
                || dimension.getAllRegions(provider).stream().anyMatch(region -> cracks(region.getHydrologyPolicy()))
                || caveBiomes(dimension, provider).stream().anyMatch(biome -> cracks(biome.getHydrologyPolicy()));
    }

    private static boolean cracks(IrisHydrologyPolicy policy) {
        return policy != null && policy.getCrevasses() != null;
    }

    /** No policy says anything about caves, so {@link #at} is null everywhere. */
    public boolean empty() {
        return empty;
    }

    /** Whether any cave pool grows plants. */
    public boolean planted() {
        return planted;
    }

    /** Chance per chunk in the scope that cracks most. */
    double crevasseChance() {
        return crevasseChance;
    }

    /** Pool sites per chunk in the busiest scope. */
    float density() {
        return density;
    }

    /** Settings of a cave biome in a region, either of which may be null, or null where no policy applies. */
    public CavePolicy at(IrisBiome biome, IrisRegion region) {
        return at("", biome, region);
    }

    /** The same where a named cave paints its walls with a biome of its own, which then sets pools and cracks but not the fluid. */
    public CavePolicy at(String painted, IrisBiome biome, IrisRegion region) {
        if (empty) {
            return null;
        }
        IrisBiome base = loaded(biomes, biome);
        Scope scope = new Scope(painted == null || painted.isEmpty() ? base : biomes.getOrDefault(painted, base), base, loaded(regions, region));
        CavePolicy known = resolved.get(scope);
        if (known == null) {
            known = resolve(scope);
            CavePolicy raced = resolved.putIfAbsent(scope, known);
            known = raced == null ? known : raced;
        }
        return known.fluid() == null && known.pools() == null && known.crevasses() == null ? null : known;
    }

    /** The pack may load a biome or region again and hand out another instance of it. */
    private static <T extends IrisRegistrant> T loaded(Map<String, T> compiled, T found) {
        return found == null || found.getLoadKey() == null ? found : compiled.getOrDefault(found.getLoadKey(), found);
    }

    private CavePolicy resolve(Scope scope) {
        List<IrisBiome> biomes = scope.cave() == null ? List.of() : List.of(scope.cave());
        String fluid = IrisHydrologyPolicy.inherited(scope.base() == null ? List.of() : List.of(scope.base()), scope.region(), dimension,
                IrisHydrologyPolicy::getFluid);
        IrisCrevasses crevasses = IrisHydrologyPolicy.inherited(biomes, scope.region(), dimension, IrisHydrologyPolicy::getCrevasses);
        boolean pools = IrisHydrologyPolicy.inherited(biomes, scope.region(), dimension, IrisHydrologyPolicy::getCavePools) != null;
        return new CavePolicy(fluid, pools ? pools(new Lookup(biomes, scope.region())) : null,
                crevasses == null ? null : this.crevasses.get(crevasses));
    }

    private CavePolicy.Pools pools(Lookup scopes) {
        int maxArea = scopes.value(IrisCavePoolPolicy::getMaxArea, base.maxArea());
        int maxDepth = scopes.value(IrisCavePoolPolicy::getMaxDepth, base.maxDepth());
        HydrologySettings.IntRange freeboard = range(scopes.value(IrisCavePoolPolicy::getFreeboard, null), base.freeboard());
        return new CavePolicy.Pools(scopes.value(IrisCavePoolPolicy::getDensity, (double) base.density()).floatValue(),
                scopes.value(IrisCavePoolPolicy::getStreamChance, base.streamChance()),
                Math.min(maxArea, scopes.value(IrisCavePoolPolicy::getMinArea, base.minArea())), maxArea, maxDepth,
                range(scopes.value(IrisCavePoolPolicy::getRadius, null), base.radius()),
                new HydrologySettings.IntRange(Math.min(freeboard.min(), maxDepth - 1), Math.min(freeboard.max(), maxDepth - 1)),
                scopes.value(IrisCavePoolPolicy::getCut, base.cut()), scopes.value(IrisCavePoolPolicy::getSteps, base.steps()),
                scopes.value(IrisCavePoolPolicy::getBed, null), scopes.value(IrisCavePoolPolicy::getRim, null),
                scopes.value(IrisCavePoolPolicy::getRimWidth, base.rimWidth()), scopes.value(IrisCavePoolPolicy::getCrust, null),
                scopes.value(IrisCavePoolPolicy::getCrustCover, base.crustCover()),
                plants.getOrDefault(scopes.value(IrisCavePoolPolicy::getDecorators, null), CavePolicy.Plants.NONE));
    }

    private static CavePolicy.Crevasses crevasses(IrisCrevasses config) {
        return new CavePolicy.Crevasses(config.getChance(), range(config.getLength(), null), range(config.getWidth(), null),
                range(config.getDepth(), null), config.getForkChance(), config.getLid(), config.getLidCover(), config.getWalls(),
                config.getBottom().getFluid(), config.getBottom().getFill(), range(config.getBottom().getDepth(), null),
                config.getBottom().getFloor());
    }

    private static HydrologySettings.IntRange range(List<Integer> written, HydrologySettings.IntRange fallback) {
        return written == null ? fallback : new HydrologySettings.IntRange(written.get(0), written.get(1));
    }

    private final class Lookup {
        private final List<IrisBiome> biomes;
        private final IrisRegion region;

        private Lookup(List<IrisBiome> biomes, IrisRegion region) {
            this.biomes = biomes;
            this.region = region;
        }

        private <T> T value(Function<IrisCavePoolPolicy, T> field, T fallback) {
            T value = IrisHydrologyPolicy.inherited(biomes, region, dimension,
                    policy -> policy.getCavePools() == null ? null : field.apply(policy.getCavePools()));
            return value == null ? fallback : value;
        }
    }

    private static final class Compiler {
        private final HydrologySettings settings;
        private final IrisDimension dimension;
        private final IrisData data;
        private final Map<String, IrisBiome> biomes = new HashMap<>();
        private final Map<String, IrisRegion> regions = new HashMap<>();
        private final Map<IrisCrevasses, CavePolicy.Crevasses> crevasses = new IdentityHashMap<>();
        private final Map<List<IrisDecorator>, CavePolicy.Plants> plants = new IdentityHashMap<>();
        private float density;
        private double crevasseChance;
        private boolean empty = true;

        private Compiler(HydrologySettings settings, IrisDimension dimension, IrisData data) {
            this.settings = settings;
            this.dimension = dimension;
            this.data = data;
            this.density = settings.underground().cavePools().density();
        }

        private void add(IrisHydrologyPolicy policy, String owner) {
            if (policy == null || policy.getFluid() == null && policy.getCavePools() == null && policy.getCrevasses() == null) {
                return;
            }
            empty = false;
            String path = owner + " hydrologyPolicy";
            if (policy.getFluid() != null) {
                settings.requireFillingFluid(policy.getFluid(), path + ".fluid");
            }
            Consumer<String> refuse = problem -> {
                throw new IllegalArgumentException(problem);
            };
            CavePolicyChecks.check(path, policy, dimension.getHydrologyPolicy(), dimension.getHydrology().getUnderground().getCavePools(), data, refuse);
            add(policy.getCavePools(), path + ".cavePools");
            add(policy.getCrevasses(), path + ".crevasses");
        }

        private void add(IrisCavePoolPolicy pools, String path) {
            if (pools != null && pools.getDensity() != null) {
                density = Math.max(density, pools.getDensity().floatValue());
            }
            if (pools != null && pools.getDecorators() != null && data != null) {
                plants.put(pools.getDecorators(), CavePolicy.Plants.compile(pools.getDecorators(), data, path + ".decorators"));
            }
        }

        private void add(IrisCrevasses crevasse, String path) {
            if (crevasse == null) {
                return;
            }
            if (crevasse.getBottom().getFluid() != null) {
                settings.requireFillingFluid(crevasse.getBottom().getFluid(), path + ".bottom.fluid");
            }
            crevasseChance = Math.max(crevasseChance, crevasse.getChance());
            crevasses.put(crevasse, crevasses(crevasse));
        }
    }

    /** @param cave the biome the cave is painted with, which is the base unless a named cave brings its own */
    private record Scope(IrisBiome cave, IrisBiome base, IrisRegion region) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Scope scope && scope.cave == cave && scope.base == base && scope.region == region;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(cave) + System.identityHashCode(base)) + System.identityHashCode(region);
        }
    }
}
