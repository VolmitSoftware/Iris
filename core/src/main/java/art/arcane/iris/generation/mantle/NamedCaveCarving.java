package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.field.AquiferPockets;
import art.arcane.iris.generation.cave.field.CaveCarver;
import art.arcane.iris.generation.cave.field.CngNoiseFactory;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/** A world owns the compiled shapes. Each vertical band resolves its own local order, including at chunk borders. */
final class NamedCaveCarving {
    private final Engine engine;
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
        this.noise = new CngNoiseFactory(PackRuntime.of(engine, engine.getData()));
        this.bottom = engine.getWorld().minHeight();
        this.height = engine.getHeight();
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

    record Terrain(int[] surface, long[] wet, int[] caps, int[] upper, int margin,
                   IrisRegion[] regions, IrisBiome[] biomes, IrisBiome[] underground) {}

    void carve(int x, int z, Terrain terrain, CaveCellSink sink, IrisDimensionCarvingResolver.State state) {
        boolean[] sealed = new boolean[256];
        for (int c = 0; c < 256; c++) {
            sealed[c] = SurfaceFluidBoundaryPlan.startY(terrain.wet[c]) != SurfaceFluidBoundaryPlan.NO_BOUNDARY;
        }
        var combinations = new HashMap<Hosts, List<IrisCave>>();
        for (int i = 1; i < boundaries.length; i++) {
            int y = boundaries[i - 1];
            var root = IrisDimensionCarvingResolver.resolveRootEntry(engine, y, state);
            var ranks = new ArrayList<Map<String, Mask>>();
            for (int c = 0; c < 256; c++) {
                int dx = c >> 4, dz = c & 15;
                int index = (dx + terrain.margin) * (16 + 2 * terrain.margin) + dz + terrain.margin;
                IrisBiome underground = terrain.underground[index];
                if (root != null) {
                    var entry = IrisDimensionCarvingResolver.resolveFromRoot(engine, root, x + dx, y, z + dz, state);
                    var resolved = IrisDimensionCarvingResolver.resolveEntryBiome(engine, entry, state);
                    if (resolved != null) underground = resolved;
                }
                Hosts hosts = new Hosts(terrain.regions[index], terrain.biomes[index], underground);
                var ordered = combinations.computeIfAbsent(hosts, h -> select(engine.getDimension(), h.region, h.surface, h.underground));
                for (int rank = 0; rank < ordered.size(); rank++) {
                    IrisCave cave = ordered.get(rank);
                    if (rank == ranks.size()) ranks.add(new LinkedHashMap<>());
                    Mask mask = ranks.get(rank).computeIfAbsent(cave.getLoadKey(), k -> new Mask(cave));
                    mask.weights[c] = 1;
                    if (underground != null) {
                        for (var local : underground.getCaveBindings().shapes()) {
                            if (local == cave) mask.cover[c] = underground.getCaveMinDepthBelowSurface();
                        }
                    }
                }
            }
            if (ranks.isEmpty()) continue;
            HeightBand band = new HeightBand(y - bottom, boundaries[i] - bottom - 1);
            // Each rank has disjoint columns. Write the strongest rank last, without a full chunk of ownership data.
            for (var masks : ranks.reversed()) {
                for (Mask mask : masks.values()) {
                    Shape shape = shapes.computeIfAbsent(mask.cave.getLoadKey(), k -> new Shape(mask.cave));
                    shape.carve(x, z, mask, terrain, band, sealed, sink, false);
                    if (terrain.upper != null) shape.carve(x, z, mask, terrain, band, sealed, sink, true);
                }
            }
        }
    }

    // Biome and region equality can traverse whole pack graphs. Compare loaded instances by identity.
    private record Hosts(IrisRegion region, IrisBiome surface, IrisBiome underground) {
        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(region) + System.identityHashCode(surface)) + System.identityHashCode(underground);
        }
        @Override public boolean equals(Object other) {
            return other instanceof Hosts h && region == h.region && surface == h.surface && underground == h.underground;
        }
    }

    private static final class Mask {
        final IrisCave cave;
        final double[] weights = new double[256];
        final int[] cover = new int[256];
        Mask(IrisCave cave) { this.cave = cave; }
    }

    /** Isolate a single design on the current terrain without loading its surrounding hosts. */
    void preview(IrisCave cave, long seed, int x, int z, int[] surface, HeightBand band, CaveCellSink sink) {
        Mask mask = new Mask(cave);
        Arrays.fill(mask.weights, 1);
        long[] wet = new long[256];
        Arrays.fill(wet, SurfaceFluidBoundaryPlan.boundary(Integer.MAX_VALUE, Integer.MAX_VALUE));
        Terrain terrain = new Terrain(surface, wet, null, null, 0, null, null, null);
        shapes.computeIfAbsent(cave.getLoadKey(), k -> new Shape(cave, seed))
                .carve(x, z, mask, terrain, band, new boolean[256], sink, false);
    }

    private final class Shape {
        final IrisCave cave;
        final CaveCarver carver;
        final AquiferPockets pockets;
        final int lavaY;
        final int fluidY;
        final MatterCavern air, lava, fluid;

        Shape(IrisCave cave) {
            this(cave, cave.generationSeed(engine.getSeedManager().getCarve()));
        }

        Shape(IrisCave cave, long seed) {
            this.cave = cave;
            this.carver = new CaveCarver(cave, noise, seed, bottom, height);
            this.pockets = cave.allowFluid() ? new AquiferPockets(noise, seed) : null;
            lavaY = cave.lavaLevel() == null ? engine.getDimension().getCaveLavaHeight() : cave.lavaLevel() - bottom;
            fluidY = cave.fluidLevel() == null ? engine.getDimension().getFluidHeight() : cave.fluidLevel() - bottom;
            air = new MatterCavern(true, cave.biome(), (byte) 3);
            lava = new MatterCavern(true, cave.biome(), (byte) 2);
            fluid = new MatterCavern(true, cave.biome(), NamedCaveFluid.code(cave.fluid(), cave.fluidRequiresFloor()));
        }

        void carve(int x, int z, Mask mask, Terrain terrain, HeightBand band, boolean[] sealed,
                   CaveCellSink sink, boolean upper) {
            int[] surface = terrain.surface;
            boolean[] closed = sealed;
            if (upper) {
                surface = new int[256];
                Arrays.fill(surface, height - 1);
                closed = new boolean[256];
                Arrays.fill(closed, true);
            }
            var columns = new CaveCarver.ChunkColumns(surface, mask.weights, closed, upper ? null : terrain.caps);
            carver.carve(x, z, columns, band, (dx, y, dz) -> {
                int c = dx * 16 + dz;
                if (upper ? y < terrain.upper[c] + Math.max(mask.cover[c], carver.surfaceClearanceAt(x + dx, z + dz)) : y > terrain.surface[c] - mask.cover[c]
                        || SurfaceFluidBoundaryPlan.protects(terrain.wet, c, y)) return;
                MatterCavern cell = air;
                if (y <= lavaY && cave.allowLava()) cell = lava;
                else if (!upper && pockets != null && y <= fluidY && terrain.surface[c] - y >= cave.fluidMinDepthBelowSurface()
                        && pockets.holdsFluidAt(x + dx, y, z + dz, fluidY)) cell = fluid;
                sink.set(dx, y, dz, cell);
                if (probe != null) probe.record(cave, dx, y, dz);
            });
        }
    }
}
