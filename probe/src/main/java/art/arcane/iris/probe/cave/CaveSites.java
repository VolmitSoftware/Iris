package art.arcane.iris.probe.cave;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.mantle.CaveShapeCells;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Chooses where to generate a biome or a shape, preferring the middle of its wide patches. */
public final class CaveSites {
    private static final CaveMap.Point CENTRE = new CaveMap.Point(0, 0);
    private static final int CANDIDATES = 2048;
    /** Clearances this close to each other count as equal. */
    private static final int GRADES = 6;
    private static final double WIDE_ENOUGH = 0.7D;
    private static final int SHAPE_PLACES = 4;
    private static final int SHAPE_GUESSES = 1024;
    private static final int SHAPE_GRID = 5;
    private static final int SHAPE_STRIDE = 32;
    private static final int STRIDE = 8;
    private static final long SEPARATION = 256L * 256L;
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};

    private final Engine engine;
    private final CaveMap map;
    private final CavePack pack;
    private final CaveShapeCells shapes;

    public CaveSites(Engine engine, CaveMap map, CavePack pack, CaveShapeCells shapes) {
        this.engine = engine;
        this.map = map;
        this.pack = pack;
        this.shapes = shapes;
    }

    private record Patch(CaveMap.Point point, int clearance) {
    }

    /** Up to {@code count} separate sites, from the biome's own patches first and from authored rooms when it has none. */
    public List<CaveSite> biome(String biome, int count, int reach) {
        List<CaveSite> ranked = ranked(biome, reach);
        List<CaveSite> chosen = new ArrayList<>();
        for (CaveSite site : ranked) {
            if (chosen.size() < count && separate(site, chosen)) {
                chosen.add(site);
            }
        }
        return chosen;
    }

    /**
     * Up to {@code count} sites for each biome, gathered into as few water plans as possible. A plan covers a window of 512 blocks,
     * needs the eight around it, and takes longer than the chunks generated in it.
     */
    public List<CaveSite> survey(List<String> biomes, int count, int reach, CaveWorkers workers) throws Exception {
        Map<String, List<CaveSite>> ranked = new ConcurrentHashMap<>();
        workers.each(engine, biomes.size(), (int index) -> ranked.put(biomes.get(index), ranked(biomes.get(index), reach)));
        Map<WindowKey, Map<String, CaveSite>> windows = new HashMap<>();
        int padding = (engine.getMantle().getRealRadius() << 4) + reach;
        for (Map.Entry<String, List<CaveSite>> biome : new TreeMap<>(ranked).entrySet()) {
            for (CaveSite site : biome.getValue()) {
                WindowKey window = site.window();
                if (window.equals(WindowKey.containing(site.blockX() - padding, site.blockZ() - padding))
                        && window.equals(WindowKey.containing(site.blockX() + padding, site.blockZ() + padding))) {
                    windows.computeIfAbsent(window, (WindowKey ignored) -> new TreeMap<>()).putIfAbsent(biome.getKey(), site);
                }
            }
        }
        Map<String, List<CaveSite>> chosen = new TreeMap<>();
        Set<WindowKey> planned = new HashSet<>();
        while (!windows.isEmpty()) {
            Comparator<Map.Entry<WindowKey, Map<String, CaveSite>>> order = Comparator.comparingDouble((Map.Entry<WindowKey, Map<String, CaveSite>> window) ->
                    window.getValue().values().stream().filter((CaveSite site) -> wanted(site, chosen, count)).count()
                            / (1D + around(window.getKey()).stream().filter((WindowKey needed) -> !planned.contains(needed)).count()));
            Map.Entry<WindowKey, Map<String, CaveSite>> best = Collections.max(windows.entrySet(),
                    order.thenComparing((Map.Entry<WindowKey, Map<String, CaveSite>> window) -> window.getKey().toString()));
            List<CaveSite> taken = best.getValue().values().stream().filter((CaveSite site) -> wanted(site, chosen, count)).toList();
            if (taken.isEmpty()) {
                break;
            }
            taken.forEach((CaveSite site) -> chosen.computeIfAbsent(site.target(), (String ignored) -> new ArrayList<>()).add(site));
            planned.addAll(around(best.getKey()));
            windows.remove(best.getKey());
        }
        List<CaveSite> sites = new ArrayList<>();
        for (String biome : biomes) {
            List<CaveSite> own = chosen.computeIfAbsent(biome, (String ignored) -> new ArrayList<>());
            for (CaveSite site : ranked.get(biome)) {
                if (wanted(site, chosen, count)) {
                    own.add(site);
                }
            }
            sites.addAll(own);
        }
        // Neighbours follow each other so that a plan is still in memory for the next site that needs it.
        sites.sort(Comparator.comparingInt((CaveSite site) -> site.chunkX() >> 8).thenComparingInt((CaveSite site) -> site.chunkZ() >> 8)
                .thenComparingInt((CaveSite site) -> site.chunkX() >> 5).thenComparingInt((CaveSite site) -> site.chunkZ() >> 5));
        return sites;
    }

    static List<WindowKey> around(WindowKey window) {
        List<WindowKey> around = new ArrayList<>(9);
        for (int index = 0; index < 9; index++) {
            around.add(new WindowKey(window.wx() + index % 3 - 1, window.wz() + index / 3 - 1));
        }
        return around;
    }

    /** Water plans needed to generate the sites. */
    public static long plans(List<CaveSite> sites) {
        return sites.stream().flatMap((CaveSite site) -> around(site.window()).stream()).distinct().count();
    }

    private static boolean wanted(CaveSite site, Map<String, List<CaveSite>> chosen, int count) {
        List<CaveSite> own = chosen.getOrDefault(site.target(), List.of());
        return own.size() < count && separate(site, own);
    }

    private static boolean separate(CaveSite site, List<CaveSite> others) {
        return others.stream().allMatch((CaveSite other) ->
                new CaveMap.Point(other.blockX(), other.blockZ()).distanceSquared(new CaveMap.Point(site.blockX(), site.blockZ())) > SEPARATION);
    }

    /** Sites of a biome, the widest patches first. Patches much narrower than the widest are left out. */
    private List<CaveSite> ranked(String biome, int reach) {
        for (CaveMap.Layer layer : map.layers()) {
            List<CaveMap.Point> middles = layer.middles(biome);
            if (middles.isEmpty()) {
                continue;
            }
            middles.sort(Comparator.comparingLong(CENTRE::distanceSquared));
            List<Patch> patches = new ArrayList<>();
            for (CaveMap.Point point : middles.subList(0, Math.min(CANDIDATES, middles.size()))) {
                patches.add(patch(layer, biome, point, reach));
            }
            int widest = patches.stream().mapToInt(Patch::clearance).max().orElseThrow();
            patches.removeIf((Patch patch) -> patch.clearance() < widest * WIDE_ENOUGH);
            patches.sort(Comparator.comparingInt((Patch patch) -> -patch.clearance() * GRADES / (DIRECTIONS.length * reach))
                    .thenComparingLong((Patch patch) -> CENTRE.distanceSquared(patch.point())));
            Integer worldY = layer == map.layers().getFirst() ? null : (layer.minY() + layer.maxY()) / 2;
            return patches.stream().map((Patch patch) -> CaveSite.at(biome, layer.name(), patch.point(), worldY)).toList();
        }
        Set<String> definitions = engine.getDimension().getSubterrainFeatures().stream()
                .filter((IrisSubterrainFeature feature) -> biome.equals(feature.getBiome()) || biome.equals(feature.getChildBiome()))
                .map(IrisSubterrainFeature::getId).collect(Collectors.toSet());
        // The largest room that fits the area comes first, then the ones that are cut off.
        return map.rooms().stream().filter((CaveMap.Room room) -> definitions.contains(room.definition()))
                .sorted(Comparator.comparing((CaveMap.Room room) -> room.reach() > reach)
                        .thenComparing(Comparator.comparingInt(CaveMap.Room::reach).reversed()).thenComparing(CaveMap.Room::id))
                .map((CaveMap.Room room) -> CaveSite.at(biome, CaveGenerator.ROOM + room.definition(), new CaveMap.Point(room.x(), room.z()), room.worldY()))
                .toList();
    }

    /** The chunk this shape carves the most cells of among a few places it reaches, or null when it reaches none of them. */
    public CaveSite shape(String key, int reach, CaveWorkers workers) throws Exception {
        IrisCave cave = pack.shape(key);
        if (cave == null || !cave.shaped()) {
            throw new IllegalArgumentException("No cave shape named " + key);
        }
        List<CaveMap.Point> places = new ArrayList<>();
        pack.hosts().forEach((String host, Collection<String> caves) -> {
            if (host.startsWith("biome ") && caves.contains(key)) {
                biome(host.substring("biome ".length()), SHAPE_PLACES, reach).stream()
                        .filter((CaveSite site) -> !site.origin().startsWith(CaveGenerator.ROOM))
                        .forEach((CaveSite site) -> places.add(new CaveMap.Point(site.blockX(), site.blockZ())));
            }
        });
        Random random = new Random(key.hashCode());
        int half = map.options().blocks() / 2;
        random.ints(SHAPE_GUESSES, -half, half).mapToObj((int x) -> new CaveMap.Point(x, random.nextInt(-half, half)))
                .sorted(Comparator.comparingLong(CENTRE::distanceSquared)).forEach(places::add);
        boolean[] reached = new boolean[places.size()];
        workers.each(engine, places.size(), (int index) ->
                reached[index] = shapes.reaching(places.get(index).x() >> 4, places.get(index).z() >> 4).contains(cave));
        // Counting cells plans the water around them, so only the first few places are searched, each closely.
        List<CaveMap.Point> chunks = new ArrayList<>();
        int kept = 0;
        for (int index = 0; index < reached.length && kept < SHAPE_PLACES; index++) {
            if (!reached[index]) {
                continue;
            }
            kept++;
            for (int offset = 0; offset < SHAPE_GRID * SHAPE_GRID; offset++) {
                chunks.add(new CaveMap.Point(places.get(index).x() + (offset % SHAPE_GRID - SHAPE_GRID / 2) * SHAPE_STRIDE,
                        places.get(index).z() + (offset / SHAPE_GRID - SHAPE_GRID / 2) * SHAPE_STRIDE));
            }
        }
        long[] cells = new long[chunks.size()];
        workers.each(engine, cells.length, (int index) -> cells[index] = shapes.carvedBy(cave, IrisContext.require().getGenerationSessionId(),
                chunks.get(index).x() >> 4, chunks.get(index).z() >> 4).cardinality());
        int best = -1;
        for (int index = 0; index < cells.length; index++) {
            best = cells[index] > (best < 0 ? 0L : cells[best]) ? index : best;
        }
        return best < 0 ? null : CaveSite.at(key, "shape", chunks.get(best), null);
    }

    private Patch patch(CaveMap.Layer layer, String biome, CaveMap.Point start, int reach) {
        CaveMap.Point point = new CaveMap.Point(
                start.x() + (extent(layer, biome, start, 1, 0, reach) - extent(layer, biome, start, -1, 0, reach)) / 2,
                start.z() + (extent(layer, biome, start, 0, 1, reach) - extent(layer, biome, start, 0, -1, reach)) / 2);
        int moved = clearance(layer, biome, point, reach);
        int stayed = clearance(layer, biome, start, reach);
        return moved >= stayed ? new Patch(point, moved) : new Patch(start, stayed);
    }

    private static int clearance(CaveMap.Layer layer, String biome, CaveMap.Point point, int reach) {
        if (!layer.biomeAt(point.x(), point.z()).equals(biome)) {
            return -1;
        }
        int clearance = 0;
        for (int[] direction : DIRECTIONS) {
            clearance += extent(layer, biome, point, direction[0], direction[1], reach);
        }
        return clearance;
    }

    private static int extent(CaveMap.Layer layer, String biome, CaveMap.Point from, int dx, int dz, int reach) {
        for (int distance = STRIDE; distance <= reach; distance += STRIDE) {
            if (!layer.biomeAt(from.x() + dx * distance, from.z() + dz * distance).equals(biome)) {
                return distance - STRIDE;
            }
        }
        return reach;
    }

    /** Runs a site choice on this thread with the engine bound to it. */
    public <T> T read(Callable<T> choice) throws Exception {
        try (GenerationSessionLease lease = engine.acquireGenerationLease("cave_sites");
             IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            return choice.call();
        } catch (GenerationSessionException failure) {
            throw new IllegalStateException("The engine closed while choosing cave sites", failure);
        }
    }
}
