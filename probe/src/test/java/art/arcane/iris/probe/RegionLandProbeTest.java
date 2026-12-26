package art.arcane.iris.probe;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandColumns;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.LandSource;
import art.arcane.iris.generation.land.SampleHills;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.probe.RealPackProbeSupport.EngineSession;
import art.arcane.iris.probe.RealPackProbeSupport.GeneratedChunk;
import art.arcane.iris.probe.RealPackProbeSupport.Workspace;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Chunks of an engine whose dimension has a region with the land of {@link SampleHills}, over the pack that trains Studio. */
public class RegionLandProbeTest {
    private static final Path TRAINING = Path.of("src/training/pack");
    private static final Path PARTS = Path.of("../core/src/test/resources/procedural-parts");
    private static final long SEED = 4242L;
    private static final int SIDE = 5;
    private static final int BOTTOM = -96;
    private static final int LOW_TOP = 320;
    private static final int FLUID = 66;
    private static final int OFFSET = FLUID - (SampleHills.SEA_LEVEL - 1);

    private static Path folder;

    @BeforeClass
    public static void copyPacks() throws IOException {
        folder = Files.createTempDirectory("iris-region-land-");
        List<String> content = List.of("deposits", "structures");
        List<String> water = List.of("caves", "carving", "subterrainFeatures", "hydrology");
        write("full", List.of());
        write("bare", content);
        write("dry", Stream.concat(content.stream(), water.stream()).toList());
        write("high", Stream.concat(content.stream(), water.stream()).toList());
        JsonObject low = read(folder.resolve("high/dimensions/training.json"));
        low.getAsJsonObject("dimensionHeight").addProperty("max", LOW_TOP);
        Files.writeString(folder.resolve("high/dimensions/training.json"), low.toString());
        Files.writeString(folder.resolve("high/regions/borrowed.json"), """
                {"name": "Borrowed", "land": {"dimension": "%s", "bend": 0}}""".formatted(SampleHills.DIMENSION));
        write("landmarks", Stream.concat(content.stream(), water.stream()).toList());
        addLandmarks(folder.resolve("landmarks"));
    }

    @AfterClass
    public static void deletePacks() throws IOException {
        ProbeWorkspaceCleanup.deleteRecursively(folder);
    }

    /** Without the caves, water, trees and buildings of Iris its ground is the highest block of its columns too. */
    @Test
    public void heightsAreTheHighestBlocksOfBothSides() throws Exception {
        assertHeights("dry", new SampleHills());
    }

    /** Four blocks of the hills do not fit below the top of this world. */
    @Test
    public void heightsStayInTheWorldWhereTheLandIsHigher() throws Exception {
        assertTrue(assertHeights("high", SampleHills.high()) > 100);
    }

    /** @return how many land columns end at the top of a world of 320 */
    private static int assertHeights(String pack, SampleHills hills) throws Exception {
        try (Workspace workspace = workspace(pack, hills); EngineSession session = workspace.openPreview(SEED)) {
            Engine engine = session.engine();
            int land = 0;
            int own = 0;
            int atTop = 0;
            for (int[] place : around(engine)) {
                GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, place[0], place[1]);
                for (int column = 0; column < 256; column++) {
                    int blockX = place[0] * 16 + column / 16;
                    int blockZ = place[1] * 16 + column % 16;
                    int highest = highest(chunk, blockX, blockZ, false);
                    String where = blockX + " " + blockZ;
                    assertEquals(where, highest, engine.getHeight(blockX, blockZ, true));
                    assertEquals(where, highest, Math.round(engine.getComplex().getHeightStream().getDouble(blockX, blockZ)));
                    assertEquals(where, highest(chunk, blockX, blockZ, true), engine.getHeight(blockX, blockZ, false));
                    if (owner(engine, blockX, blockZ) == LandPlan.IRIS) {
                        own++;
                    } else {
                        land++;
                        atTop += highest == LOW_TOP - 1 - BOTTOM ? 1 : 0;
                    }
                }
            }
            assertTrue(land + " " + own, land > 2000 && own > 1000);
            return atTop;
        }
    }

    @Test
    public void landIsWrittenAsItsDimensionMakesIt() throws Exception {
        try (Workspace workspace = workspace("bare"); EngineSession session = workspace.openPreview(SEED)) {
            Engine engine = session.engine();
            LandRuntime runtime = engine.getComplex().getLand();
            Land hills = runtime.lands().getFirst();
            assertEquals(OFFSET, hills.offset());
            for (int[] place : around(engine)) {
                GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, place[0], place[1]);
                LandColumns columns = runtime.columns(place[0], place[1]);
                LandBlocks blocks = runtime.chunk(hills, place[0], place[1]);
                for (int column = 0; column < 256; column++) {
                    int x = column / 16;
                    int z = column % 16;
                    int blockX = place[0] * 16 + x;
                    int blockZ = place[1] * 16 + z;
                    boolean isLand = owner(engine, blockX, blockZ) != LandPlan.IRIS;
                    assertEquals(isLand, engine.getRegion(blockX, blockZ).getLand() != null);
                    IrisBiome surface = engine.getSurfaceBiome(blockX, blockZ);
                    assertEquals(isLand, surface.getLoadKey().startsWith("sample:"));
                    if (!isLand) {
                        continue;
                    }
                    String where = blockX + " " + blockZ;
                    int ground = columns.ground(x, z) - BOTTOM;
                    assertEquals(where, "minecraft:bedrock", key(chunk, blockX, 0, blockZ));
                    assertEquals(where, "minecraft:stone", key(chunk, blockX, 10, blockZ));
                    for (int y = Math.max(ground, FLUID - BOTTOM) + 1; y < chunk.height(); y++) {
                        assertEquals(where + " " + y, "minecraft:air", key(chunk, blockX, y, blockZ));
                    }
                    for (int y = ground + 1; y <= FLUID - BOTTOM; y++) {
                        assertEquals(where + " " + y, "minecraft:water", key(chunk, blockX, y, blockZ));
                    }
                    assertEquals(where, hills.source().states().name(blocks.block(x, blocks.floor(x, z) - 1, z)), key(chunk, blockX, ground, blockZ));
                    assertEquals(where, surface.getLoadKey(), chunk.biomeAt(blockX, ground, blockZ).key());
                    assertEquals(where, surface.getLoadKey(), engine.getBiome(blockX, ground, blockZ).getLoadKey());
                }
            }
        }
    }

    @Test
    public void chunksAreTheSameAloneInAnyOrderAndFromManyThreads() throws Exception {
        try (Workspace workspace = workspace("full")) {
            Map<String, Integer> expected = new TreeMap<>();
            List<int[]> chunks;
            try (EngineSession session = workspace.openPreview(SEED)) {
                chunks = around(session.engine());
                for (int[] place : chunks) {
                    expected.put(place[0] + " " + place[1], hash(session.engine(), place));
                }
            }
            try (EngineSession session = workspace.openPreview(SEED)) {
                List<int[]> shuffled = new ArrayList<>(chunks);
                Collections.shuffle(shuffled, new Random(3L));
                Map<String, Integer> found = new ConcurrentHashMap<>();
                shuffled.parallelStream().forEach(place -> found.put(place[0] + " " + place[1], hash(session.engine(), place)));
                assertEquals(expected, new TreeMap<>(found));
            }
            int[] alone = chunks.get(SIDE * SIDE / 2);
            try (EngineSession session = workspace.openPreview(SEED)) {
                assertEquals(expected.get(alone[0] + " " + alone[1]).intValue(), hash(session.engine(), alone));
            }
        }
    }

    /** Structures ask for owners while a chunk waits for them, and the owner of a landmark's region depends on the ground. */
    @Test(timeout = 180_000)
    public void landmarksWithLandNeverWaitForTheirOwnChunks() throws Exception {
        try (Workspace workspace = workspace("landmarks")) {
            Map<String, Integer> expected = new TreeMap<>();
            List<int[]> chunks;
            try (EngineSession session = workspace.openPreview(SEED)) {
                Engine engine = session.engine();
                Map<String, Integer> asked = installStructures(engine);
                chunks = around(engine);
                for (int[] place : chunks) {
                    expected.put(place[0] + " " + place[1], hash(engine, place));
                }
                assertFalse(asked.isEmpty());
                Set<String> shown = new TreeSet<>();
                for (int blockX = -256; blockX < 256; blockX += 8) {
                    for (int blockZ = -256; blockZ < 256; blockZ += 8) {
                        shown.add(engine.getRegion(blockX, blockZ).getLoadKey());
                    }
                }
                assertEquals(Set.of("borrowed", "country", "east", "west"), shown);
            }
            try (EngineSession session = workspace.openPreview(SEED)) {
                installStructures(session.engine());
                Map<String, Integer> found = new ConcurrentHashMap<>();
                chunks.reversed().parallelStream().forEach(place -> found.put(place[0] + " " + place[1], hash(session.engine(), place)));
                assertEquals(expected, new TreeMap<>(found));
            }
        }
    }

    /** Asks as the structures of the game do, which hold a lock for each chunk that they look at. */
    private static Map<String, Integer> installStructures(Engine engine) {
        Map<String, Integer> asked = new ConcurrentHashMap<>();
        engine.setLandBeards((land, chunkX, chunkZ) -> {
            for (int chunk = 0; chunk < 9; chunk++) {
                int blockX = (chunkX + chunk / 3 - 1) * 16;
                int blockZ = (chunkZ + chunk % 3 - 1) * 16;
                asked.computeIfAbsent(blockX + " " + blockZ, place -> owner(engine, blockX, blockZ));
            }
            return null;
        });
        return asked;
    }

    private static Workspace workspace(String pack) throws Exception {
        return workspace(pack, new SampleHills());
    }

    private static Workspace workspace(String pack, SampleHills hills) throws Exception {
        Workspace workspace = RealPackProbeSupport.openWorkspace(folder.resolve(pack).toFile(), "training", "[land]");
        LandSource source = dimension -> hills;
        IrisServices.register(EnginePlatformHooks.class, new EnginePlatformHooks() {
            @Override
            public LandSource landSource(Engine engine) {
                return source;
            }
        });
        return workspace;
    }

    /** A square of chunks around the first border that is near the middle of the world. */
    private static List<int[]> around(Engine engine) {
        LandPlan plan = engine.getComplex().getLand().plan();
        for (int distance = 0; distance < 200; distance++) {
            if (plan.reach(distance, 0) == LandPlan.Reach.MIXED) {
                List<int[]> chunks = new ArrayList<>();
                for (int chunk = 0; chunk < SIDE * SIDE; chunk++) {
                    chunks.add(new int[]{distance + chunk / SIDE - SIDE / 2, chunk % SIDE - SIDE / 2});
                }
                assertFalse(chunks.stream().allMatch(place -> plan.reach(place[0], place[1]) == LandPlan.Reach.MIXED));
                return chunks;
            }
        }
        throw new AssertionError("No border was found");
    }

    private static int owner(Engine engine, int blockX, int blockZ) {
        return engine.getComplex().getLand().plan().owner(blockX, blockZ);
    }

    private static int highest(GeneratedChunk chunk, int blockX, int blockZ, boolean orFluid) {
        for (int y = chunk.height() - 1; y >= 0; y--) {
            String block = key(chunk, blockX, y, blockZ);
            if (!block.equals("minecraft:air") && (orFluid || !block.equals("minecraft:water"))) {
                return y;
            }
        }
        return -1;
    }

    private static String key(GeneratedChunk chunk, int blockX, int y, int blockZ) {
        NativeBlockState state = chunk.blockAt(blockX, y, blockZ);
        if (state == null || state.isAir()) {
            return "minecraft:air";
        }
        String key = state.key();
        int properties = key.indexOf('[');
        return properties < 0 ? key : key.substring(0, properties);
    }

    private static int hash(Engine engine, int[] place) {
        GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, place[0], place[1]);
        int hash = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < chunk.height(); y++) {
                    NativeBlockState state = chunk.blocks().getRaw(x, y, z);
                    NativeBiome biome = chunk.biomes().getRaw(x, y, z);
                    hash = 31 * hash + (state == null || state.isAir() ? 0 : state.key().hashCode()) + 7 * (biome == null ? 0 : biome.key().hashCode());
                }
            }
        }
        return hash;
    }

    /** @param left what the dimension goes without. A pack that lacks anything has no objects and plants either. */
    private static void write(String name, List<String> left) throws IOException {
        Path pack = folder.resolve(name);
        for (Path part : List.of(TRAINING, PARTS)) {
            try (Stream<Path> files = Files.walk(part)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    Path copy = pack.resolve(part.relativize(file).toString());
                    Files.createDirectories(copy.getParent());
                    Files.writeString(copy, file.getParent().getFileName().toString().equals("biomes") && !left.isEmpty()
                            ? without(read(file), List.of("objects", "decorators")).toString() : Files.readString(file));
                }
            }
        }
        JsonObject dimension = read(pack.resolve("dimensions/training.json"));
        JsonArray regions = new JsonArray();
        regions.add("country");
        regions.add("borrowed");
        dimension.add("regions", regions);
        dimension.addProperty("regionZoom", 0.4);
        dimension.addProperty("fluidHeight", FLUID);
        dimension.getAsJsonObject("dimensionHeight").addProperty("min", BOTTOM);
        dimension.getAsJsonObject("dimensionHeight").addProperty("max", 384);
        Files.writeString(pack.resolve("dimensions/training.json"), without(dimension, left).toString());
        Files.writeString(pack.resolve("regions/borrowed.json"), """
                {"name": "Borrowed", "land": {"dimension": "%s"}}""".formatted(SampleHills.DIMENSION));
    }

    /** Landmarks on Iris ground and on land, whose image shows two regions that differ only in their names. */
    private static void addLandmarks(Path pack) throws IOException {
        JsonObject dimension = read(pack.resolve("dimensions/training.json"));
        dimension.add("landmarks", JsonParser.parseString("""
                [{"id": "anywhere", "spacing": 12, "radius": 40, "attempts": 1, "probes": [{"maxSlope": 6, "targetY": 80}, {"x": 20, "minY": 40}],
                  "variants": [{"imageMaps": [{"key": "twins", "map": "twins", "application": "REGION"}]}]},
                 {"id": "rooted", "spacing": 12, "radius": 24, "attempts": 2, "probes": [{"biomes": ["hills", "cliffs"]}],
                  "variants": [{"imageMaps": [{"key": "twins", "map": "twins", "application": "REGION"}]}]}]"""));
        Files.writeString(pack.resolve("dimensions/training.json"), dimension.toString());
        for (String region : List.of("east", "west")) {
            Files.writeString(pack.resolve("regions/" + region + ".json"), """
                    {"name": "Twin", "land": {"dimension": "%s"}}""".formatted(SampleHills.DIMENSION));
        }
        BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(1, 0, 0xFFFFFF);
        Files.createDirectories(pack.resolve("images"));
        Files.createDirectories(pack.resolve("image-maps"));
        ImageIO.write(image, "png", pack.resolve("images/twins.png").toFile());
        Files.writeString(pack.resolve("image-maps/twins.json"), """
                {"source": "twins", "type": "COLOR_MAP", "outOfBounds": "CLAMP", "colors": {"#000000": "west", "#FFFFFF": "east"}}""");
    }

    private static JsonObject read(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    private static JsonObject without(JsonObject json, List<String> names) {
        names.forEach(json::remove);
        return json;
    }
}
