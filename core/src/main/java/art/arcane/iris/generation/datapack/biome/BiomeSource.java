package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Where the biomes of a dimension lie. The biomes are numbered in the order in which the source names them. */
public final class BiomeSource {
    private static final String LISTS = "worldgen/multi_noise_biome_source_parameter_list";

    // Mods put it where their region keeps the biomes of the dimension.
    private static final String OWN = "terrablender:deferred_placeholder";
    private static final List<ClimatePoint> NETHER = List.of(
            nether(0F, 0F, 0F, "nether_wastes"),
            nether(0F, -0.5F, 0F, "soul_sand_valley"),
            nether(0.4F, 0F, 0F, "crimson_forest"),
            nether(0F, 0.5F, 0.375F, "warped_forest"),
            nether(-0.5F, 0F, 0.175F, "basalt_deltas"));

    enum Kind {FIXED, CHECKERBOARD, THE_END, MULTI_NOISE}

    final Kind kind;
    final int shift;
    /** The biomes of each region. The first is that of the dimension itself. */
    final ClimateTree[] climates;
    /** Where the regions of mods lie, null without them. */
    final Patches regions;
    /** What mods put into the End, or null. */
    final EndBiomes end;
    private final List<LandBiome> biomes;

    private BiomeSource(Kind kind, int shift, ClimateTree[] climates, Patches regions, EndBiomes end, List<LandBiome> biomes) {
        this.kind = kind;
        this.shift = shift;
        this.climates = climates;
        this.regions = regions;
        this.end = end;
        this.biomes = List.copyOf(biomes);
    }

    /** @param placement the biomes that mods place in code, or null */
    public static BiomeSource read(DataFiles files, Json source, DataFile placement, long seed) {
        String type = DataFiles.fullId(source.need("type").asString());
        BiomeSource plain = switch (type) {
            case "minecraft:fixed" -> of(files, Kind.FIXED, 0, List.of(id(source.need("biome"))));
            case "minecraft:checkerboard" -> checkerboard(files, source);
            case "minecraft:the_end" -> of(files, Kind.THE_END, 0, FixedNames.endBiomes());
            case "minecraft:multi_noise" -> multiNoise(files, source.has("biomes") ? points(source.get("biomes")) : list(files, source.need("preset")));
            default -> throw new IllegalArgumentException("unknown biome source " + type);
        };
        if (placement == null) {
            return plain;
        }
        try {
            Json placed = placement.json();
            if (plain.kind == Kind.THE_END && placed.has("end")) {
                return withEnd(files, plain, placed.get("end"), seed);
            }
            if (plain.kind == Kind.MULTI_NOISE && placed.has("regions")) {
                return withRegions(files, plain, placed.get("regions"), seed);
            }
            throw new IllegalArgumentException("it says nothing about the biome source " + type);
        } catch (IllegalArgumentException error) {
            throw new DatapackException(placement.origin() + ": " + error.getMessage(), error);
        }
    }

    private static BiomeSource withEnd(DataFiles files, BiomeSource plain, Json areas, long seed) {
        Numbers numbers = new Numbers(files, plain.biomes);
        EndBiomes end = EndBiomes.read(areas, seed, numbers::of);
        return new BiomeSource(Kind.THE_END, 0, null, null, end, numbers.biomes);
    }

    private static BiomeSource withRegions(DataFiles files, BiomeSource plain, Json regions, long seed) {
        Numbers numbers = new Numbers(files, plain.biomes);
        List<ClimateTree> trees = new ArrayList<>(List.of(plain.climates));
        List<Json> list = regions.need("list").elements();
        int[] weights = new int[list.size()];
        weights[0] = list.getFirst().need("weight").asInt();
        ownBiomes(list.getFirst().need("name").asString(), biome -> files.find(LandBiome.REGISTRY, biome) != null)
                .forEach(point -> numbers.of(point.biome()));
        for (Json region : list.subList(1, list.size())) {
            List<ClimatePoint> points = points(region.need("biomes"));
            // The game leaves a region without biomes out of its draw.
            if (!points.isEmpty()) {
                weights[trees.size()] = region.need("weight").asInt();
                trees.add(new ClimateTree(points, biome -> biome.equals(OWN) ? ClimateTree.OWN : numbers.of(biome)));
            }
        }
        Patches patches = trees.size() == 1 ? null : new Patches(seed, regions.need("size").asInt(), Arrays.copyOf(weights, trees.size()));
        return new BiomeSource(Kind.MULTI_NOISE, 0, trees.toArray(ClimateTree[]::new), patches, null, numbers.biomes);
    }

    /** The biomes of the game that TerraBlender lists for the first region. They count for the order in which features grow. */
    private static List<ClimatePoint> ownBiomes(String region, Predicate<String> exists) {
        return switch (region) {
            case "minecraft:overworld" -> OverworldBiomes.list(exists);
            case "minecraft:nether" -> NETHER.stream().filter(point -> exists.test(point.biome())).toList();
            default -> List.of();
        };
    }

    /** Numbers biomes in the order in which they are named. */
    private static final class Numbers {
        private final DataFiles files;
        private final List<LandBiome> biomes;
        private final Map<String, Integer> numbers = new HashMap<>();

        /** @param known the biomes that have the first numbers */
        private Numbers(DataFiles files, List<LandBiome> known) {
            this.files = files;
            biomes = new ArrayList<>(known);
            for (LandBiome biome : known) {
                numbers.put(biome.id(), numbers.size());
            }
        }

        private int of(String biome) {
            Integer known = numbers.get(biome);
            if (known != null) {
                return known;
            }
            numbers.put(biome, biomes.size());
            biomes.add(LandBiome.read(files, biome));
            return biomes.size() - 1;
        }
    }

    private static String id(Json json) {
        return DataFiles.fullId(json.asString());
    }

    private static BiomeSource of(DataFiles files, Kind kind, int shift, List<String> ids) {
        List<LandBiome> biomes = new ArrayList<>();
        for (String id : ids) {
            biomes.add(LandBiome.read(files, id));
        }
        return new BiomeSource(kind, shift, null, null, null, biomes);
    }

    private static BiomeSource checkerboard(DataFiles files, Json source) {
        List<String> ids = new ArrayList<>();
        for (Json biome : files.list(LandBiome.REGISTRY, source.need("biomes"))) {
            ids.add(id(biome));
        }
        int scale = source.has("scale") ? source.get("scale").asInt() : 2;
        if (ids.isEmpty() || scale < 0 || scale > 62) {
            throw new IllegalArgumentException("a checkerboard needs biomes and a scale from 0 to 62");
        }
        return of(files, Kind.CHECKERBOARD, scale + 2, ids);
    }

    private static BiomeSource multiNoise(DataFiles files, List<ClimatePoint> points) {
        Numbers numbers = new Numbers(files, List.of());
        ClimateTree[] climates = {new ClimateTree(points, numbers::of)};
        return new BiomeSource(Kind.MULTI_NOISE, 0, climates, null, null, numbers.biomes);
    }

    private static List<ClimatePoint> points(Json entries) {
        List<ClimatePoint> points = new ArrayList<>();
        for (Json entry : entries.elements()) {
            points.add(ClimatePoint.read(entry));
        }
        return points;
    }

    private static List<ClimatePoint> list(DataFiles files, Json list) {
        if (list.isObject()) {
            return preset(files, list);
        }
        DataFile file = files.get(LISTS, id(list));
        try {
            return preset(files, file.json());
        } catch (IllegalArgumentException error) {
            throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
        }
    }

    private static List<ClimatePoint> preset(DataFiles files, Json list) {
        String preset = id(list.need("preset"));
        return switch (preset) {
            case "minecraft:overworld" -> OverworldBiomes.list(biome -> files.find(LandBiome.REGISTRY, biome) != null);
            case "minecraft:nether" -> NETHER;
            default -> throw new IllegalArgumentException("unknown preset " + preset);
        };
    }

    private static ClimatePoint nether(float temperature, float humidity, float offset, String biome) {
        Span zero = Span.at(0F);
        return new ClimatePoint(Span.at(temperature), Span.at(humidity), zero, zero, zero, zero, Span.quantize(offset), "minecraft:" + biome);
    }

    public List<LandBiome> biomes() {
        return biomes;
    }

    /** The biome of a cell in sources that need no climate. */
    int patterned(int quartX, int quartZ) {
        return kind == Kind.FIXED ? 0 : Math.floorMod((quartX >> shift) + (quartZ >> shift), biomes.size());
    }

    int region(int quartX, int quartZ) {
        return regions == null ? 0 : regions.at(quartX, quartZ);
    }

    /** The biome of a cell of the End, where {@code height} is the erosion of its chunk. */
    static int end(float height) {
        if (height > 0.25D) {
            return 1;
        }
        if (height >= -0.0625D) {
            return 2;
        }
        return height < -0.21875D ? 3 : 4;
    }

    static boolean isCentralEnd(int quartX, int quartZ) {
        long chunkX = quartX >> 2;
        long chunkZ = quartZ >> 2;
        return chunkX * chunkX + chunkZ * chunkZ <= 4096L;
    }
}
