package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.LandSource;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.probe.RealPackProbeSupport.EngineSession;
import art.arcane.iris.probe.RealPackProbeSupport.GeneratedChunk;
import art.arcane.iris.probe.RealPackProbeSupport.Workspace;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Minecraft's own overworld as the land of a region beside the hills of Iris, before features. The dimension has the
 * default heights of Iris, whose sea lies one block higher, so one block at the top of the land is cut off.
 */
public final class RegionLand264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final long SEED = 77L;
    private static final int CHUNKS = 6;
    private static final int WIDTH = CHUNKS * 16;
    private static final int BOTTOM = -64;
    private static final int SEA = 63;
    private static final int TOP = 320;
    private static final int[] SIDES_X = {1, 0, -1, 0};
    private static final int[] SIDES_Z = {0, 1, 0, -1};

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static LandGame game;

    // By X, then Z, from the lower corner of the chunks. Heights count from the bottom of the world.
    private final int[] grounds = new int[WIDTH * WIDTH];
    private final int[] waters = new int[WIDTH * WIDTH];

    /** The registries of the game load only once. */
    @BeforeClass
    public static void open() throws Exception {
        game = LandGame.of(Map.of());
    }

    @AfterClass
    public static void close() throws Exception {
        game.close();
    }

    @Test
    public void theBorderHasNoStepsAndHoldsItsWater() throws Exception {
        try (Workspace workspace = workspace(game.files(), "meeting"); EngineSession session = workspace.openPreview(SEED)) {
            Engine engine = session.engine();
            LandRuntime runtime = engine.getComplex().getLand();
            int[] corner = border(runtime.plan());
            Set<String> solid = game.files().tag("block", "minecraft:blocks_motion_in_heightmap");
            for (int chunk = 0; chunk < CHUNKS * CHUNKS; chunk++) {
                read(engine, corner, chunk, solid);
            }
            int met = 0;
            for (int x = 1; x < WIDTH - 1; x++) {
                for (int z = 1; z < WIDTH - 1; z++) {
                    int blockX = corner[0] * 16 + x;
                    int blockZ = corner[1] * 16 + z;
                    for (int side = 0; side < SIDES_X.length; side++) {
                        int place = x * WIDTH + z;
                        int other = place + SIDES_X[side] * WIDTH + SIDES_Z[side];
                        String where = blockX + " " + blockZ + " beside " + grounds[other];
                        if (waters[place] > grounds[place]) {
                            assertTrue(where + ": water at " + waters[place], Math.max(grounds[other], waters[other]) >= waters[place]);
                        } else if (isUncarved(runtime, blockX, blockZ, grounds[place]) && waters[other] <= grounds[other]
                                && runtime.plan().owner(blockX + SIDES_X[side], blockZ + SIDES_Z[side]) == LandPlan.IRIS) {
                            assertTrue(where + ": ground at " + grounds[place], Math.abs(grounds[place] - grounds[other]) <= Math.max(2, step(runtime, corner, x, z)));
                            met++;
                        }
                    }
                }
            }
            assertTrue("only " + met, met > 80);
            assertMountain(engine, solid);
        }
    }

    /** The Overworld and the Nether with its roof, which lies about 95 blocks above the sea of the other. */
    @Test
    public void twoLandsOfTheGameMeet() throws Exception {
        try (Workspace workspace = workspace(game.files(), "lands"); EngineSession session = workspace.openPreview(1337L)) {
            LandRuntime runtime = session.engine().getComplex().getLand();
            int met = 0;
            int walls = 0;
            int highest = 0;
            for (int blockX = 232; blockX < 632; blockX++) {
                for (int blockZ = -40; blockZ < 360; blockZ++) {
                    for (int side = 0; side < 2; side++) {
                        int otherX = blockX + SIDES_X[side];
                        int otherZ = blockZ + SIDES_Z[side];
                        int owner = runtime.plan().owner(blockX, blockZ);
                        int other = runtime.plan().owner(otherX, otherZ);
                        if (owner != LandPlan.IRIS && other != LandPlan.IRIS && owner != other) {
                            int step = Math.abs(top(runtime, owner, blockX, blockZ) - top(runtime, other, otherX, otherZ));
                            met++;
                            walls += step > 6 ? 1 : 0;
                            highest = Math.max(highest, step);
                        }
                    }
                }
            }
            assertTrue("only " + met, met > 500);
            assertTrue(walls + " of " + met + ", highest " + highest, walls <= met / 50);
            // The roof of the Nether at a bay of the Overworld.
            Set<String> blocks = new HashSet<>(game.files().tag("block", "minecraft:blocks_motion_in_heightmap"));
            blocks.add("minecraft:water");
            int nether = highest(RealPackProbeSupport.generateChunk(session.engine(), 22, 4), 360, 79, blocks) + BOTTOM;
            int overworld = highest(RealPackProbeSupport.generateChunk(session.engine(), 22, 5), 360, 80, blocks) + BOTTOM;
            assertEquals(SEA, overworld);
            assertEquals(SEA + 2, nether);
        }
    }

    /** The highest block of a land column before carvers and surface rules, which is water in a lake. */
    private static int top(LandRuntime runtime, int owner, int blockX, int blockZ) {
        Land land = runtime.lands().get(owner);
        return runtime.column(land, blockX, blockZ).surface() - 1 + land.offset() + runtime.plan().shift(blockX, blockZ);
    }

    /** The highest mountain of the land around the middle of the world. */
    private static void assertMountain(Engine engine, Set<String> solid) {
        LandRuntime runtime = engine.getComplex().getLand();
        Land land = runtime.lands().getFirst();
        assertEquals(1, land.offset());
        int highest = 0;
        int[] place = new int[2];
        for (int blockX = -3000; blockX < 3000; blockX += 100) {
            for (int blockZ = -3000; blockZ < 3000; blockZ += 100) {
                int floor = runtime.plan().single(blockX, blockZ) == LandPlan.IRIS ? 0 : runtime.column(land, blockX, blockZ).floor();
                if (floor > highest) {
                    highest = floor;
                    place = new int[]{blockX, blockZ};
                }
            }
        }
        assertTrue("only " + highest, highest > 170);
        GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, place[0] >> 4, place[1] >> 4);
        for (int column = 0; column < 256; column++) {
            int blockX = chunk.chunkX() * 16 + column / 16;
            int blockZ = chunk.chunkZ() * 16 + column % 16;
            assertEquals(blockX + " " + blockZ, highest(chunk, blockX, blockZ, solid), engine.getHeight(blockX, blockZ, true));
        }
    }

    private void read(Engine engine, int[] corner, int chunk, Set<String> solid) {
        GeneratedChunk made = RealPackProbeSupport.generateChunk(engine, corner[0] + chunk / CHUNKS, corner[1] + chunk % CHUNKS);
        for (int column = 0; column < 256; column++) {
            int blockX = made.chunkX() * 16 + column / 16;
            int blockZ = made.chunkZ() * 16 + column % 16;
            int place = (chunk / CHUNKS * 16 + column / 16) * WIDTH + chunk % CHUNKS * 16 + column % 16;
            grounds[place] = highest(made, blockX, blockZ, solid);
            waters[place] = highest(made, blockX, blockZ, Set.of("minecraft:water"));
            assertEquals(blockX + " " + blockZ, grounds[place], engine.getHeight(blockX, blockZ, true));
        }
    }

    /** Whether no cave opens the ground of a land column. The border meets the ground as it is without caves. */
    private static boolean isUncarved(LandRuntime runtime, int blockX, int blockZ, int ground) {
        int owner = runtime.plan().owner(blockX, blockZ);
        if (owner == LandPlan.IRIS) {
            return false;
        }
        Land land = runtime.lands().get(owner);
        return ground + BOTTOM >= runtime.column(land, blockX, blockZ).floor() - 1 + land.offset() + runtime.plan().shift(blockX, blockZ);
    }

    /** The highest step of the land itself beside one of its columns. */
    private int step(LandRuntime runtime, int[] corner, int x, int z) {
        int step = 0;
        for (int otherX = x - 1; otherX <= x + 1; otherX++) {
            for (int otherZ = z - 1; otherZ <= z + 1; otherZ++) {
                if (runtime.plan().owner(corner[0] * 16 + otherX, corner[1] * 16 + otherZ) != LandPlan.IRIS) {
                    step = Math.max(step, Math.abs(grounds[x * WIDTH + z] - grounds[otherX * WIDTH + otherZ]));
                }
            }
        }
        return step;
    }

    private static int highest(GeneratedChunk chunk, int blockX, int blockZ, Set<String> blocks) {
        for (int y = chunk.height() - 1; y >= 0; y--) {
            NativeBlockState state = chunk.blockAt(blockX, y, blockZ);
            String key = state == null ? "minecraft:air" : state.key();
            int properties = key.indexOf('[');
            if (blocks.contains(properties < 0 ? key : key.substring(0, properties))) {
                return y;
            }
        }
        return -1;
    }

    /** The lower corner of the square of chunks around the first border near the middle of the world. */
    private static int[] border(LandPlan plan) {
        for (int chunkX = 0; chunkX < 400; chunkX++) {
            if (plan.reach(chunkX, 0) == LandPlan.Reach.MIXED) {
                return new int[]{chunkX - CHUNKS / 2, -CHUNKS / 2};
            }
        }
        throw new AssertionError("No border was found");
    }

    private Workspace workspace(DataFiles files, String dimension) throws Exception {
        Path pack = folder.getRoot().toPath().resolve("pack");
        write(pack, "dimensions/meeting", """
                {"name": "Meeting", "version": 1, "mode": {"type": "OVERWORLD"}, "environment": "NORMAL", "logicalHeight": 384,
                 "dimensionHeight": {"min": %d, "max": %d}, "fluidHeight": %d, "landChance": 1, "caveProfile": {"enabled": false},
                 "regions": ["hills", "overworld"], "regionStyle": {"style": "CELLULAR"}}""".formatted(BOTTOM, TOP, SEA));
        write(pack, "dimensions/lands", """
                {"name": "Lands", "version": 1, "mode": {"type": "OVERWORLD"}, "environment": "NORMAL", "logicalHeight": 384,
                 "dimensionHeight": {"min": %d, "max": %d}, "fluidHeight": %d, "landChance": 0.7, "caveProfile": {"enabled": false},
                 "regions": ["hills", "overworld", "nether"], "regionZoom": 5,
                 "regionStyle": {"style": "CELLULAR", "fracture": {"style": "SIMPLEX", "octaves": 2, "multiplier": 60}}}""".formatted(BOTTOM, TOP, SEA));
        write(pack, "regions/nether", "{\"name\": \"Nether\", \"land\": {\"dimension\": \"minecraft:the_nether\"}}");
        write(pack, "regions/overworld", "{\"name\": \"Overworld\", \"land\": {\"dimension\": \"minecraft:overworld\"}}");
        write(pack, "regions/hills", "{\"name\": \"Hills\", \"landBiomes\": [\"hills\"], \"seaBiomes\": [\"hills\"], \"shoreBiomes\": [\"hills\"]}");
        write(pack, "biomes/hills", """
                {"name": "Hills", "derivative": "minecraft:plains", "generators": [{"generator": "hills", "min": 30, "max": 90}],
                 "layers": [{"minHeight": 1, "maxHeight": 1, "palette": [{"block": "minecraft:grass_block"}]},
                  {"minHeight": 3, "maxHeight": 3, "palette": [{"block": "minecraft:dirt"}]}]}""");
        write(pack, "generators/hills", """
                {"seed": 7, "interpolator": {"function": "BICUBIC", "horizontalScale": 28}, "composite": [{"seed": 1, "style": {"style": "SIMPLEX", "zoom": 6}}]}""");
        Workspace workspace = RealPackProbeSupport.openWorkspace(pack.toFile(), dimension, "[land]");
        LandSource source = name -> files;
        IrisServices.register(EnginePlatformHooks.class, new EnginePlatformHooks() {
            @Override
            public LandSource landSource(Engine engine) {
                return source;
            }
        });
        return workspace;
    }

    private static void write(Path pack, String name, String json) throws IOException {
        Path file = pack.resolve(name + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }
}
