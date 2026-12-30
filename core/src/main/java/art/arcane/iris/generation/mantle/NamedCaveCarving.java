package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.CavePillars;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.field.AquiferPockets;
import art.arcane.iris.generation.cave.field.CarveSink;
import art.arcane.iris.generation.cave.field.CaveCarver;
import art.arcane.iris.generation.cave.field.CngNoiseFactory;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** A world owns the compiled shapes. Each vertical band resolves its own local order, including at chunk borders. */
final class NamedCaveCarving {
    private final Engine engine;
    private final CaveWorld world;
    private final CngNoiseFactory noise;
    private final int bottom;
    private final int height;
    private final int[] boundaries;
    private final Map<String, Shape> shapes = new ConcurrentHashMap<>();

    private final CaveProbe probe;

    NamedCaveCarving(Engine engine) {
        this(engine, null);
    }

    NamedCaveCarving(Engine engine, CaveProbe probe) {
        this.probe = probe;
        this.engine = engine;
        this.world = CaveWorld.of(engine);
        this.noise = new CngNoiseFactory(world.noise());
        this.bottom = world.bottom();
        this.height = world.height();
        TreeSet<Integer> cuts = new TreeSet<>(List.of(bottom, bottom + height));
        for (var entry : engine.getDimension().getCarving()) {
            if (entry == null || !entry.isEnabled() || entry.getWorldYRange() == null) continue;
            var range = entry.getWorldYRange();
            cuts.add(Math.clamp((int) Math.ceil(range.getMin()), bottom, bottom + height));
            cuts.add(Math.clamp((int) Math.floor(range.getMax()) + 1, bottom, bottom + height));
        }
        boundaries = cuts.stream().mapToInt(Integer::intValue).toArray();
    }

    static List<IrisCave> select(CaveHost... hosts) {
        var selected = new LinkedHashMap<String, IrisCave>();
        for (var host : hosts) {
            if (host == null) continue;
            if (host.getCaveMode() != CaveHost.Mode.ADD) selected.clear();
            if (host.getCaveMode() == CaveHost.Mode.DISABLE) continue;
            for (var cave : host.getCaveBindings().shapes()) selected.putIfAbsent(cave.getLoadKey(), cave);
        }
        var ordered = new ArrayList<>(selected.values());
        ordered.sort(Comparator.comparingInt(IrisCave::priority).reversed());
        return ordered;
    }

    record Terrain(int[] surface, long[] wet, int[] caps, int[] cutOffCeilings, int[] upper, int margin,
                   IrisRegion[] regions, IrisBiome[] biomes, IrisBiome[] underground, WaterCaveCorridor corridor, double[] landRoom) {
        boolean cutsOff(int column, int y) {
            return cutOffCeilings != null && y > cutOffCeilings[column];
        }
    }

    void carve(int x, int z, Terrain terrain, CaveCellSink sink, IrisDimensionCarvingResolver.State state, HeightBand limit) {
        select(x, z, terrain, state, limit, sink, null);
    }

    /** Submit the selected shapes before the CPU works through the noise profiles.
     * Keep writes local to this chunk and replay the same ranks and pillar restoration afterwards. */
    Consumer<CaveCellSink> prepare(int x, int z, Terrain terrain, IrisDimensionCarvingResolver.State state, HeightBand limit) {
        List<Consumer<CaveCellSink>> passes = new ArrayList<>();
        select(x, z, terrain, state, limit, null, passes);
        return sink -> {
            for (var pass : passes) pass.accept(sink);
        };
    }

    private void select(int x, int z, Terrain terrain, IrisDimensionCarvingResolver.State state, HeightBand limit,
                        CaveCellSink sink, List<Consumer<CaveCellSink>> passes) {
        boolean[] sealed = new boolean[256];
        for (int c = 0; c < 256; c++) {
            sealed[c] = SurfaceFluidBoundaryPlan.startY(terrain.wet[c]) != SurfaceFluidBoundaryPlan.NO_BOUNDARY;
        }
        var combinations = new HashMap<Hosts, List<IrisCave>>();
        Map<String, StandingPillars> pillars = new LinkedHashMap<>();
        var edge = state.ceiling(engine);
        for (int i = 1; i < boundaries.length; i++) {
            int y = boundaries[i - 1];
            boolean above = edge != null && y == edge.level() + 1;
            int lowest = y - bottom - (above ? edge.variation() : 0);
            if (lowest > limit.highestY()) break;
            var root = IrisDimensionCarvingResolver.resolveRootEntry(engine, y, state);
            var ranks = new ArrayList<Map<String, Mask>>();
            // Include the same halo that supplies the profile blend. A shape tapers only
            // where its key disappears, even when its rank or biome changes next door.
            int side = 16 + 2 * terrain.margin;
            List<List<IrisCave>> field = new ArrayList<>(side * side);
            IrisBiome[] hosts = new IrisBiome[256];
            Hosts key = null;
            List<IrisCave> caves = null;
            for (int index = 0; index < side * side; index++) {
                int dx = index / side - terrain.margin, dz = index % side - terrain.margin;
                IrisBiome underground = terrain.underground[index];
                if (root != null) {
                    var entry = IrisDimensionCarvingResolver.resolveFromRoot(engine, root, x + dx, y, z + dz, state);
                    var resolved = IrisDimensionCarvingResolver.resolveEntryBiome(engine, entry, state);
                    if (resolved != null) underground = resolved;
                }
                if (dx >= 0 && dz >= 0 && dx < 16 && dz < 16) hosts[dx * 16 + dz] = underground;
                if (key == null || !key.are(terrain.regions[index], terrain.biomes[index], underground)) {
                    key = new Hosts(terrain.regions[index], terrain.biomes[index], underground);
                    caves = combinations.computeIfAbsent(key, h -> select(engine.getDimension(), h.region, h.surface, h.underground));
                }
                field.add(caves);
            }
            Set<String> everywhere = listedEverywhere(field);
            for (int c = 0; c < 256; c++) {
                int index = ((c >> 4) + terrain.margin) * side + (c & 15) + terrain.margin;
                var ordered = field.get(index);
                var underground = hosts[c];
                for (int rank = 0; rank < ordered.size(); rank++) {
                    IrisCave cave = ordered.get(rank);
                    if (rank == ranks.size()) ranks.add(new LinkedHashMap<>());
                    Mask mask = ranks.get(rank).computeIfAbsent(cave.getLoadKey(), k -> new Mask(cave, new double[256]));
                    double weight = everywhere.contains(cave.getLoadKey()) ? 1D : edgeWeight(field, index, terrain.margin, cave);
                    mask.weights[c] = weight * (terrain.landRoom == null ? 1D : terrain.landRoom[c]);
                    if (underground != null) {
                        for (var local : underground.getCaveBindings().shapes()) {
                            if (local == cave) mask.cover[c] = underground.getCaveMinDepthBelowSurface();
                        }
                    }
                }
            }
            if (ranks.isEmpty()) continue;
            boolean below = edge != null && boundaries[i] - 1 == edge.level();
            int[] roof = below ? edge.limits(x, z, bottom, true) : null;
            int[] floor = above ? edge.limits(x, z, bottom, false) : null;
            HeightBand band = new HeightBand(Math.max(limit.lowestY(), lowest),
                    Math.min(limit.highestY(), boundaries[i] - bottom - 1 + (below ? edge.variation() : 0)));
            // Each rank has disjoint columns. Write the strongest rank last, without a full chunk of ownership data.
            for (var masks : ranks.reversed()) {
                for (Mask mask : masks.values()) {
                    Shape shape = shapes.computeIfAbsent(mask.cave.getLoadKey(), k -> shapeOf(mask.cave));
                    mask.floor = floor;
                    mask.roof = roof;
                    StandingPillars standing = shape.keepsPillars
                            ? pillars.computeIfAbsent(mask.cave.getLoadKey(), k -> new StandingPillars(height)) : null;
                    shape.carve(x, z, mask, terrain, band, sealed, sink, standing, false, passes);
                    if (terrain.upper != null) shape.carve(x, z, mask, terrain, band, sealed, sink, standing, true, passes);
                }
            }
        }
        for (var standing : pillars.values()) {
            if (passes == null) standing.restore(sink);
            else passes.add(standing::restore);
        }
    }

    /** Keys of the caves that every column lists. Those have no edge in this chunk to taper towards. */
    static Set<String> listedEverywhere(List<List<IrisCave>> field) {
        Set<String> shared = keysOf(field.getFirst());
        Set<List<IrisCave>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<IrisCave> last = field.getFirst();
        for (List<IrisCave> caves : field) {
            if (caves != last && seen.add(caves)) shared.retainAll(keysOf(caves));
            last = caves;
        }
        return shared;
    }

    private static Set<String> keysOf(List<IrisCave> caves) {
        Set<String> keys = new HashSet<>();
        for (IrisCave cave : caves) keys.add(cave.getLoadKey());
        return keys;
    }

    static double edgeWeight(List<List<IrisCave>> field, int index, int margin, IrisCave cave) {
        int side = 16 + 2 * margin;
        var center = field.get(index);
        for (int distance = 1; distance <= margin; distance++) {
            for (int dx = -distance; dx <= distance; dx++) {
                for (int dz = -distance; dz <= distance; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != distance) continue;
                    var adjacent = field.get(index + dx * side + dz);
                    if (adjacent == center) continue;
                    boolean shared = false;
                    for (var other : adjacent) {
                        if (other == cave || other.getLoadKey().equals(cave.getLoadKey())) {
                            shared = true;
                            break;
                        }
                    }
                    if (!shared) return (distance - 0.5) / margin;
                }
            }
        }
        return 1;
    }

    // Biome and region equality can traverse whole pack graphs. Compare loaded instances by identity.
    private record Hosts(IrisRegion region, IrisBiome surface, IrisBiome underground) {
        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(region) + System.identityHashCode(surface)) + System.identityHashCode(underground);
        }
        @Override public boolean equals(Object other) {
            return other instanceof Hosts h && h.are(region, surface, underground);
        }

        private boolean are(IrisRegion region, IrisBiome surface, IrisBiome underground) {
            return this.region == region && this.surface == surface && this.underground == underground;
        }
    }

    private Shape shapeOf(IrisCave cave) {
        return new Shape(world, noise, cave, cave.generationSeed(world.seed()), probe);
    }

    static final class Mask {
        final IrisCave cave;
        final double[] weights;
        final int[] cover = new int[256];
        int[] floor, roof;
        Mask(IrisCave cave, double[] weights) {
            this.cave = cave;
            this.weights = weights;
        }
    }

    /** What a carved block holds, painted by one biome. */
    private record Contents(MatterCavern air, MatterCavern lava, MatterCavern fluid) {
        static Contents of(IrisCave cave, String biome) {
            return new Contents(new MatterCavern(true, biome, (byte) 3), new MatterCavern(true, biome, (byte) 2),
                    new MatterCavern(true, biome, NamedCaveFluid.code(cave.fluid(), cave.fluidRequiresFloor())));
        }
    }

    static final class Shape {
        final IrisCave cave;
        final CaveProbe probe;
        final CaveCarver carver;
        final boolean keepsPillars;
        final AquiferPockets pockets;
        final int lavaY;
        final int fluidY;
        final int height;
        final Contents room, byPillar;

        Shape(CaveWorld world, CngNoiseFactory noise, IrisCave cave, long seed, CaveProbe probe) {
            this.cave = cave;
            this.probe = probe;
            this.height = world.height();
            this.carver = new CaveCarver(cave, noise, seed, world.bottom(), height, world.varyWalls());
            CavePillars pillars = cave.cavern().flatMap(CaveCavern::pillars).orElse(null);
            this.keepsPillars = pillars != null;
            this.pockets = cave.allowFluid() ? new AquiferPockets(noise, seed) : null;
            lavaY = cave.lavaTop(world.bottom(), world.lavaHeight());
            fluidY = cave.fluidLevel() == null ? world.fluidHeight() : cave.fluidLevel() - world.bottom();
            room = Contents.of(cave, cave.biome());
            byPillar = pillars == null || pillars.biome().isEmpty() ? room : Contents.of(cave, pillars.biome());
        }

        void carve(int x, int z, Mask mask, Terrain terrain, HeightBand band, boolean[] sealed,
                   CaveCellSink sink, StandingPillars pillars, boolean upper) {
            carve(x, z, mask, terrain, band, sealed, sink, pillars, upper, null);
        }

        void carve(int x, int z, Mask mask, Terrain terrain, HeightBand band, boolean[] sealed,
                   CaveCellSink sink, StandingPillars pillars, boolean upper, List<Consumer<CaveCellSink>> passes) {
            int[] surface = terrain.surface;
            boolean[] closed = sealed;
            if (upper) {
                surface = new int[256];
                Arrays.fill(surface, height - 1);
                closed = new boolean[256];
                Arrays.fill(closed, true);
            }
            CaveCarver.ChunkColumns columns = new CaveCarver.ChunkColumns(surface, mask.weights, closed, upper ? null : terrain.caps,
                    mask.floor, mask.roof, terrain.corridor);
            if (passes == null) {
                carver.carve(x, z, columns, band, placement(x, z, mask, terrain, surface, sink, pillars, upper));
                return;
            }
            var plan = carver.prepare(x, z, columns, band, true);
            if (plan == CaveCarver.Plan.EMPTY) return;
            int[] ground = surface;
            passes.add(target -> plan.carve(placement(x, z, mask, terrain, ground, target, pillars, upper)));
        }

        private CarveSink placement(int x, int z, Mask mask, Terrain terrain, int[] ground,
                                    CaveCellSink sink, StandingPillars pillars, boolean upper) {
            return new CarveSink() {
                @Override
                public void carve(int dx, int y, int dz) {
                    open(dx, y, dz, room);
                }

                @Override
                public void carveByPillar(int dx, int y, int dz) {
                    open(dx, y, dz, byPillar);
                }

                private void open(int dx, int y, int dz, Contents contents) {
                    int c = dx * 16 + dz;
                    if (keepsRock(c, y)) return;
                    MatterCavern cell = contents.air;
                    if (y <= lavaY) cell = contents.lava;
                    else if (!upper && pockets != null && y <= fluidY && ground[c] - y >= cave.fluidMinDepthBelowSurface()
                            && pockets.holdsFluidAt(x + dx, y, z + dz, fluidY)) cell = contents.fluid;
                    sink.set(dx, y, dz, cell);
                    if (pillars != null) pillars.open(dx, y, dz);
                    if (probe != null) probe.record(cave, dx, y, dz);
                }

                @Override
                public void stand(int dx, int y, int dz, boolean bears) {
                    if (pillars != null && !keepsRock(dx * 16 + dz, y)) pillars.stand(dx, y, dz, bears);
                }

                private boolean keepsRock(int c, int y) {
                    if (upper) {
                        return y < terrain.upper[c] + Math.max(mask.cover[c], carver.surfaceClearanceAt(x + (c >> 4), z + (c & 15)));
                    }
                    return y > ground[c] - mask.cover[c] || terrain.cutsOff(c, y) || SurfaceFluidBoundaryPlan.protects(terrain.wet, c, y);
                }
            };
        }
    }
}
