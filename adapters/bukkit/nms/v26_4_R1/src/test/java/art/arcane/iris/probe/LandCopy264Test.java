package art.arcane.iris.probe;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackStack;
import art.arcane.iris.generation.datapack.terrain.LandChunk;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.platform.land.ServerLands;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The land that a world reads back from its own copy, against the land of the game's complete files. */
public final class LandCopy264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final String OVERWORLD = HeadlessLand.VANILLA.get(0);
    private static final long SEED = 8_675_309L;
    private static final int EXAMPLES = 4;
    /** The second region is a desert with a warm sea, whatever the climate. */
    private static final String REGIONS = """
            {"regions": {"size": 1, "list": [{"name": "minecraft:overworld", "weight": 1}, {"name": "test:dry", "weight": 1, "biomes": [
             {"biome": "minecraft:warm_ocean", "parameters": {"temperature": 0, "humidity": 0, "continentalness": [-1.2, -0.19], "erosion": 0,
              "depth": 0, "weirdness": 0, "offset": 0}},
             {"biome": "minecraft:desert", "parameters": {"temperature": 0, "humidity": 0, "continentalness": [-0.19, 1], "erosion": 0,
              "depth": 0, "weirdness": 0, "offset": 0}}]}]}}""";

    private static HeadlessLand game;
    private static PackFiles vanilla;

    @Rule
    public final TemporaryFolder world = new TemporaryFolder();

    private final List<String> differences = new ArrayList<>();
    private final Set<InferredType> met = EnumSet.noneOf(InferredType.class);
    private final Set<String> metBiomes = new TreeSet<>();
    private int solidColumns;

    @BeforeClass
    public static void open() throws IOException {
        game = HeadlessLand.vanilla();
        vanilla = LandGame.vanilla();
    }

    @AfterClass
    public static void close() throws IOException {
        if (game != null) {
            game.close();
        }
    }

    /** One dimension of one stack of files. */
    private record Read(LandDimension land, LandGenerator generator, IrisBiome[] kinds) {
        private static Read of(DataFiles files, String dimension) {
            LandDimension land = LandDimension.load(files, dimension, LandDimension.NORMAL, SEED);
            return new Read(land, land.generator(), LandBiomes.of(land, files));
        }

        /** The first chunk along X with a beach in its corner. */
        private int shore() {
            for (int chunkX = 0; chunkX < 2_000; chunkX++) {
                if (kinds[generator.biome(chunkX << 4, land.seaLevel(), 0)].getInferredType() == InferredType.SHORE) {
                    return chunkX;
                }
            }
            throw new AssertionError("No beach was found");
        }

        private String block(int block) {
            return land.states().name(block);
        }

        private String biome(int biome) {
            return land.biomes().get(biome).id() + ' ' + kinds[biome].getInferredType();
        }
    }

    private void compare(String dimension, int chunks, PackFiles... packs) {
        List<PackFiles> complete = new ArrayList<>(List.of(vanilla));
        complete.addAll(List.of(packs));
        Read expected = Read.of(new PackStack(complete), dimension);
        ServerLands lands = new ServerLands(game, world.getRoot().toPath());
        lands.files(dimension);
        Read actual = Read.of(lands.files(dimension), dimension);
        for (int i = 0; i < chunks; i++) {
            compare(expected, actual, i * 53 - 400, i * i * 7 - 900);
        }
        if (dimension.equals(OVERWORLD)) {
            compare(expected, actual, expected.shore(), 0);
        }
        assertEquals(dimension + ": " + differences.size() + " differences", List.of(), differences.stream().limit(EXAMPLES).toList());
    }

    private void compare(Read expected, Read actual, int chunkX, int chunkZ) {
        LandChunk wanted = expected.generator().chunk(chunkX, chunkZ);
        LandChunk given = actual.generator().chunk(chunkX, chunkZ);
        String chunk = "chunk " + chunkX + ", " + chunkZ + ", ";
        int bottom = expected.land().minY();
        for (int column = 0; column < 256; column++) {
            int x = column >> 4;
            int z = column & 15;
            same(chunk + "floor at " + x + ", " + z, wanted.floor(x, z), given.floor(x, z));
            same(chunk + "surface at " + x + ", " + z, wanted.surface(x, z), given.surface(x, z));
            solidColumns += wanted.floor(x, z) > bottom ? 1 : 0;
            for (int y = bottom; y < bottom + expected.land().height(); y++) {
                same(chunk + "block at " + x + ", " + y + ", " + z, expected.block(wanted.block(x, y, z)), actual.block(given.block(x, y, z)));
            }
        }
        int blockX = chunkX << 4;
        int blockZ = chunkZ << 4;
        same(chunk + "bare floor", expected.generator().column(blockX, blockZ).floor(), actual.generator().column(blockX, blockZ).floor());
        for (int cell = 0; cell < expected.land().height() * 4; cell++) {
            int biome = wanted.biome(cell >> 2 & 3, cell >> 4, cell & 3);
            same(chunk + "biome of cell " + cell, expected.biome(biome), actual.biome(given.biome(cell >> 2 & 3, cell >> 4, cell & 3)));
            met.add(expected.kinds()[biome].getInferredType());
            metBiomes.add(expected.land().biomes().get(biome).id());
        }
    }

    private void same(String where, Object wanted, Object given) {
        if (!wanted.equals(given)) {
            differences.add(where + " is " + given + " and not " + wanted);
        }
    }

    @Test
    public void overworld_isTheLandOfTheGamesFiles() {
        compare(OVERWORLD, 24);
        assertEquals(EnumSet.of(InferredType.SEA, InferredType.SHORE, InferredType.LAND), met);
        assertEquals(25 * 256, solidColumns);
    }

    @Test
    public void netherAndEnd_areTheLandOfTheGamesFiles() {
        compare(HeadlessLand.VANILLA.get(1), 4);
        compare(HeadlessLand.VANILLA.get(2), 12);
        assertTrue(metBiomes.toString(), metBiomes.size() > 4);
    }

    @Test
    public void overworldWithRegionsOfAMod_keepsThem() {
        game.placement(OVERWORLD, REGIONS);
        try {
            compare(OVERWORLD, 16, PackFiles.of("mods", PackFormat.CURRENT, new TreeMap<>(Map.of(
                    "data/minecraft/iris/biome_placement/overworld.json", REGIONS.getBytes(StandardCharsets.UTF_8)))));
        } finally {
            game.placement(OVERWORLD, null);
        }
        assertTrue(metBiomes.toString(), metBiomes.containsAll(Set.of("minecraft:desert", "minecraft:warm_ocean")) && metBiomes.size() > 4);
    }
}
