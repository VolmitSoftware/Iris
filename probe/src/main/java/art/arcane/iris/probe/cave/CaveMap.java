package art.arcane.iris.probe.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.subterrain.SubterrainBounds;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/** Where cave biomes, regions and authored rooms fall over a large square around the origin, without generating chunks. */
public final class CaveMap {
    /** Regions and surface biomes only need to be found, not measured, so they are read on every eighth grid point. */
    private static final int COARSE = 8;
    private static final int ROOM_TILE = 2048;

    public record Options(int blocks, int points, int lines, int step) {
        public Options {
            if (blocks < 1024 || points < 1 || lines < 1 || step < 1 || blocks % points != 0) {
                throw new IllegalArgumentException("The map needs a width of at least 1024 blocks that its points divide evenly");
            }
        }

        public int spacing() {
            return blocks / points;
        }

        int origin() {
            return -blocks / 2;
        }

        int samples() {
            return blocks / step;
        }

        int line(int index) {
            return origin() + (int) ((index + 0.5D) * blocks / lines);
        }
    }

    public record Point(int x, int z) {
        long distanceSquared(Point other) {
            long dx = x - other.x;
            long dz = z - other.z;
            return dx * dx + dz * dz;
        }
    }

    public record Cover(long points, CaveLengths alongX, CaveLengths alongZ) {
    }

    public record Room(String id, String biome, SubterrainBounds bounds, int x, int worldY, int z) {
        public String definition() {
            return id.substring(0, id.lastIndexOf(':'));
        }

        /** Blocks from the middle to the farthest side. */
        int reach() {
            return Math.max(Math.max(x - bounds.minX(), bounds.maxX() - x), Math.max(z - bounds.minZ(), bounds.maxZ() - z));
        }
    }

    private interface Biomes {
        IrisBiome at(int x, int z);
    }

    /** One horizontal sheet of cave biomes: the region caves, or the biomes of one carving depth. */
    public static final class Layer {
        private final String name;
        private final int minY;
        private final int maxY;
        private final Biomes biomes;
        private final CaveKeys keys;
        private final Options options;
        private final int[][] grid;
        private final int[][] alongX;
        private final int[][] alongZ;

        private Layer(String name, int minY, int maxY, Biomes biomes, CaveKeys keys, Options options) {
            this.name = name;
            this.minY = minY;
            this.maxY = maxY;
            this.biomes = biomes;
            this.keys = keys;
            this.options = options;
            this.grid = new int[options.points()][options.points()];
            this.alongX = new int[options.lines()][options.samples()];
            this.alongZ = new int[options.lines()][options.samples()];
        }

        public String name() {
            return name;
        }

        public int minY() {
            return minY;
        }

        public int maxY() {
            return maxY;
        }

        public String biomeAt(int x, int z) {
            return keys.name(id(x, z));
        }

        private int id(int x, int z) {
            IrisBiome biome = biomes.at(x, z);
            return biome == null || biome.getLoadKey() == null ? 0 : keys.id(biome.getLoadKey());
        }

        private void sampleRow(int row) {
            int z = options.origin() + row * options.spacing();
            for (int column = 0; column < options.points(); column++) {
                grid[row][column] = id(options.origin() + column * options.spacing(), z);
            }
        }

        private void sampleLine(int line) {
            boolean x = line < options.lines();
            int[] target = x ? alongX[line] : alongZ[line - options.lines()];
            int fixed = options.line(x ? line : line - options.lines());
            for (int sample = 0; sample < target.length; sample++) {
                int moving = options.origin() + sample * options.step();
                target[sample] = x ? id(moving, fixed) : id(fixed, moving);
            }
        }

        public SortedMap<String, Cover> cover() {
            long[] points = new long[keys.size()];
            for (int[] row : grid) {
                for (int id : row) {
                    points[id]++;
                }
            }
            CaveLengths[] x = chords(alongX);
            CaveLengths[] z = chords(alongZ);
            SortedMap<String, Cover> cover = new TreeMap<>();
            for (int id = 1; id < points.length; id++) {
                if (points[id] > 0L || x[id].count() > 0L || z[id].count() > 0L) {
                    cover.put(keys.name(id), new Cover(points[id], x[id], z[id]));
                }
            }
            return cover;
        }

        private CaveLengths[] chords(int[][] lines) {
            CaveLengths[] chords = new CaveLengths[keys.size()];
            for (int id = 0; id < chords.length; id++) {
                chords[id] = new CaveLengths();
            }
            for (int[] line : lines) {
                CaveRuns.scan(line, line.length, (int key, int start, int length, boolean cut) -> {
                    if (!cut) {
                        chords[key].add(length * options.step());
                    }
                });
            }
            return chords;
        }

        /** Middles of every chord through this biome, or its grid points when no line crossed a patch. */
        List<Point> middles(String biome) {
            int id = keys.id(biome);
            List<Point> middles = new ArrayList<>();
            for (int index = 0; index < options.lines(); index++) {
                int fixed = options.line(index);
                CaveRuns.scan(alongX[index], options.samples(), (int key, int start, int length, boolean cut) -> {
                    if (key == id) {
                        middles.add(new Point(options.origin() + (start + length / 2) * options.step(), fixed));
                    }
                });
                CaveRuns.scan(alongZ[index], options.samples(), (int key, int start, int length, boolean cut) -> {
                    if (key == id) {
                        middles.add(new Point(fixed, options.origin() + (start + length / 2) * options.step()));
                    }
                });
            }
            for (int row = 0; middles.isEmpty() && row < grid.length; row++) {
                for (int column = 0; column < grid.length; column++) {
                    if (grid[row][column] == id) {
                        middles.add(new Point(options.origin() + column * options.spacing(), options.origin() + row * options.spacing()));
                    }
                }
            }
            return middles;
        }
    }

    private final Options options;
    private final List<Layer> layers;
    private final SortedMap<String, Integer> regions;
    private final Set<String> surfaceBiomes;
    private final List<Room> rooms;
    private final Set<String> roomChildren;

    private CaveMap(Options options, List<Layer> layers, SortedMap<String, Integer> regions, Set<String> surfaceBiomes, List<Room> rooms,
                    Set<String> roomChildren) {
        this.options = options;
        this.layers = layers;
        this.regions = regions;
        this.surfaceBiomes = surfaceBiomes;
        this.rooms = rooms;
        this.roomChildren = roomChildren;
    }

    public static CaveMap sample(Engine engine, Options options, CaveWorkers workers) throws Exception {
        IrisComplex complex = engine.getComplex();
        List<Layer> layers = layers(engine, options);
        for (Layer layer : layers) {
            workers.each(engine, options.points() + 2 * options.lines(), (int task) -> {
                if (task < options.points()) {
                    layer.sampleRow(task);
                } else {
                    layer.sampleLine(task - options.points());
                }
            });
        }
        Map<String, Integer> regions = new ConcurrentHashMap<>();
        Set<String> surface = ConcurrentHashMap.newKeySet();
        workers.each(engine, options.points() / COARSE, (int row) -> {
            int z = options.origin() + row * COARSE * options.spacing();
            for (int x = options.origin(); x < options.origin() + options.blocks(); x += COARSE * options.spacing()) {
                IrisRegion region = complex.getRegionStream().get(x, z);
                IrisBiome biome = complex.getNaturalTrueBiomeStream().get(x, z);
                regions.merge(region.getLoadKey(), 1, Integer::sum);
                if (biome != null) {
                    surface.add(biome.getLoadKey());
                }
            }
        });
        List<Room> rooms = rooms(engine, options, workers);
        return new CaveMap(options, layers, new TreeMap<>(regions), new TreeSet<>(surface), rooms, roomChildren(engine, rooms, workers));
    }

    private static List<Layer> layers(Engine engine, Options options) {
        CaveKeys keys = new CaveKeys();
        List<Layer> layers = new ArrayList<>();
        int bottom = engine.getWorld().minHeight();
        int top = engine.getWorld().maxHeight();
        layers.add(new Layer("caves", bottom, top, (int x, int z) -> engine.getComplex().getCaveBiomeStream().get(x, z), keys, options));
        int start = bottom;
        for (int y = bottom + 1; y <= top; y++) {
            IrisDimensionCarvingEntry root = IrisDimensionCarvingResolver.resolveRootEntry(engine, start);
            if (y < top && IrisDimensionCarvingResolver.resolveRootEntry(engine, y) == root) {
                continue;
            }
            if (root != null) {
                int middle = (start + y - 1) / 2;
                layers.add(new Layer(root.getId(), start, y - 1,
                        (int x, int z) -> IrisDimensionCarvingResolver.resolveBiome(engine, x, middle, z, null), keys, options));
            }
            start = y;
        }
        return layers;
    }

    private static List<Room> rooms(Engine engine, Options options, CaveWorkers workers) throws Exception {
        SubterrainPlanner planner = engine.getComplex().getSubterrainPlanner();
        if (!engine.getDimension().allowsSubterrainFeatures() || planner == null || planner.isEmpty()) {
            return List.of();
        }
        int tiles = (options.blocks() + ROOM_TILE - 1) / ROOM_TILE;
        Map<String, Room> rooms = new ConcurrentHashMap<>();
        workers.each(engine, tiles * tiles, (int tile) -> {
            int x = options.origin() + tile % tiles * ROOM_TILE;
            int z = options.origin() + tile / tiles * ROOM_TILE;
            for (SubterrainPlan plan : planner.plansForBounds(x, z, x + ROOM_TILE - 1, z + ROOM_TILE - 1)) {
                rooms.computeIfAbsent(plan.id(), (String id) ->
                        new Room(id, plan.biome(), plan.bounds(), plan.centerX(), plan.centerY(), plan.centerZ()));
            }
        });
        return List.copyOf(new TreeMap<>(rooms).values());
    }

    /** Secondary biomes are only decided cell by cell, so the first rooms of every definition are read on a coarse lattice. */
    private static Set<String> roomChildren(Engine engine, List<Room> rooms, CaveWorkers workers) throws Exception {
        int perDefinition = 6;
        Map<String, Integer> taken = new TreeMap<>();
        List<Room> read = rooms.stream().filter((Room room) -> taken.merge(room.definition(), 1, Integer::sum) <= perDefinition).toList();
        Set<String> found = ConcurrentHashMap.newKeySet();
        workers.each(engine, read.size(), (int index) -> {
            Room room = read.get(index);
            SubterrainBounds bounds = room.bounds();
            for (int x = bounds.minX(); x <= bounds.maxX(); x += 3) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z += 3) {
                    for (int y = bounds.minY(); y <= bounds.maxY(); y += 2) {
                        SubterrainCell cell = engine.getComplex().getSubterrainPlanner().sample(x, y, z);
                        if (cell.occupied() && cell.room().featureId().equals(room.id()) && !cell.room().biome().equals(room.biome())) {
                            found.add(cell.room().biome());
                        }
                    }
                }
            }
        });
        return new TreeSet<>(found);
    }

    public Options options() {
        return options;
    }

    public List<Layer> layers() {
        return layers;
    }

    public SortedMap<String, Integer> regions() {
        return regions;
    }

    public Set<String> surfaceBiomes() {
        return surfaceBiomes;
    }

    public List<Room> rooms() {
        return rooms;
    }

    /** Biomes that carve: those of the cave sheets and of the surface. Rooms paint with a biome but never run its shapes. */
    public Set<String> hostBiomes() {
        Set<String> hosts = new TreeSet<>(surfaceBiomes);
        for (Layer layer : layers) {
            hosts.addAll(layer.cover().keySet());
        }
        return hosts;
    }

    public Set<String> roomBiomes() {
        Set<String> biomes = new TreeSet<>(roomChildren);
        for (Room room : rooms) {
            biomes.add(room.biome());
        }
        biomes.remove("");
        return biomes;
    }
}
