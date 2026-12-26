package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Whole chunks before features against the game, block for block and biome for biome. */
public final class LandTerrainParity264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final long[] SEEDS = {0L, 8_675_309L, -4_611_686_018_427_387_904L};
    private static final int[][] CHUNKS = {{0, 0}, {-1, 7}, {13, -24}, {-310, -905}, {2_048, 77}, {-1_800_000, 1_799_999}};

    private static LandGame game;

    @BeforeClass
    public static void open() throws IOException {
        game = LandGame.of(LandTerrainPack.files());
    }

    @AfterClass
    public static void close() throws IOException {
        if (game != null) {
            game.close();
        }
    }

    @Test
    public void vanillaDimensionsAreEqual() {
        List<String> differences = new ArrayList<>();
        compare("minecraft:overworld", LandDimension.NORMAL, differences);
        compare("minecraft:overworld", "minecraft:large_biomes", differences);
        compare("minecraft:overworld", "minecraft:amplified", differences);
        compare("minecraft:the_nether", LandDimension.NORMAL, differences);
        compare("minecraft:the_end", LandDimension.NORMAL, differences);
        assertEquals(List.of(), differences);
    }

    @Test
    public void rulesAndBiomeSourcesOfAPackAreEqual() {
        List<String> differences = new ArrayList<>();
        Set<String> placed = new TreeSet<>();
        for (String dimension : List.of("checkerboard", "checkerboard_tag", "listed", "end")) {
            placed.addAll(compare("land_test:" + dimension, LandDimension.NORMAL, differences).placed());
        }
        assertEquals(List.of(), differences);
        for (String block : List.of("bedrock", "packed_ice", "tuff", "snow_block", "terracotta", "orange_terracotta", "dirt", "gravel",
                "granite", "gold_ore", "raw_gold_block", "andesite", "stone", "water")) {
            assertTrue(block + " is missing in " + placed, placed.stream().anyMatch(state -> state.startsWith("Block{minecraft:" + block + "}")));
        }
        assertTrue(placed.contains("Block{minecraft:deepslate}[axis=x]"));
    }

    @Test
    public void carversOfAPackAreEqual() {
        List<String> differences = new ArrayList<>();
        Compared compared = compare("land_test:hollow", LandDimension.NORMAL, differences);
        assertEquals(List.of(), differences);
        assertTrue("only " + compared.carved() + " blocks were carved", compared.carved() > 50_000L);
    }

    @Test
    public void bareColumnsAreEqual() {
        List<String> differences = new ArrayList<>();
        for (String dimension : List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end", "land_test:checkerboard", "land_test:hollow")) {
            for (long seed : SEEDS) {
                LandComparison comparison = new LandComparison(game, dimension, LandDimension.NORMAL, seed);
                for (int[] chunk : CHUNKS) {
                    comparison.compareColumns(chunk[0] * 16, chunk[1] * 16, 5, 3);
                    comparison.compareColumns(chunk[0] * 16 + 7, chunk[1] * 16 - 3, 1, 3);
                    comparison.compareColumns(chunk[0] * 16, chunk[1] * 16, 16, 3);
                }
                if (!comparison.isEqual()) {
                    differences.add(dimension + ", seed " + seed + ": " + comparison);
                }
            }
        }
        assertEquals(List.of(), differences);
    }

    @Test
    public void groundAroundStructuresIsEqual() {
        List<String> differences = new ArrayList<>();
        for (String dimension : List.of("minecraft:overworld", "minecraft:the_nether")) {
            LandDimension land = LandDimension.load(game.files(), dimension, LandDimension.NORMAL, SEEDS[1]);
            LandComparison comparison = new LandComparison(game, dimension, LandDimension.NORMAL, SEEDS[1]);
            for (int[] chunk : CHUNKS) {
                int minX = chunk[0] * 16;
                int minZ = chunk[1] * 16;
                int ground = dimension.endsWith("nether") ? 60 : land.generator().column(minX + 6, minZ + 6).floor();
                comparison.compare(chunk[0], chunk[1], structures(minX, ground, minZ));
            }
            if (!comparison.isEqual()) {
                differences.add(dimension + ": " + comparison);
            }
            assertTrue(dimension + " has only " + comparison.shapedBlocks, comparison.shapedBlocks > 2_000L);
        }
        assertEquals(List.of(), differences);
    }

    private static LandBeard structures(int x, int ground, int z) {
        return new LandBeard(List.of(
                new LandBeard.Piece(x + 2, ground + 4, z + 3, x + 10, ground + 10, z + 9, LandBeard.Adjustment.BEARD_THIN, 1),
                new LandBeard.Piece(x - 5, ground - 10, z - 2, x + 3, ground - 2, z + 4, LandBeard.Adjustment.BEARD_BOX, 2),
                new LandBeard.Piece(x + 8, ground + 1, z + 8, x + 14, ground + 5, z + 14, LandBeard.Adjustment.BURY, 0),
                new LandBeard.Piece(x + 12, ground - 30, z - 6, x + 20, ground - 20, z + 3, LandBeard.Adjustment.ENCAPSULATE, 0),
                new LandBeard.Piece(x, ground - 5, z, x + 15, ground + 5, z + 15, LandBeard.Adjustment.NONE, 3)),
                List.of(new LandBeard.Junction(x + 4, ground, z + 14), new LandBeard.Junction(x - 11, ground + 2, z + 3),
                        new LandBeard.Junction(x + 27, ground, z + 5)));
    }

    /** What the game did in the chunks of one dimension. */
    private record Compared(Set<String> placed, long carved) {
    }

    private static Compared compare(String dimension, String preset, List<String> differences) {
        Set<String> placed = new TreeSet<>();
        long carved = 0L;
        for (long seed : SEEDS) {
            LandComparison comparison = new LandComparison(game, dimension, preset, seed);
            for (int[] chunk : CHUNKS) {
                comparison.compare(chunk[0], chunk[1]);
            }
            if (!comparison.isEqual()) {
                differences.add(dimension + " of " + preset + ", seed " + seed + ": " + comparison);
            }
            placed.addAll(comparison.placed().keySet());
            carved += comparison.carved();
        }
        return new Compared(placed, carved);
    }
}
