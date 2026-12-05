package art.arcane.iris.probe;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public final class GenerationDiffComparisonTest {
    private static final String[] BASELINE_BLOCKS = {"minecraft:air", "minecraft:stone", "minecraft:water", "minecraft:iron_ore",
            "minecraft:oak_leaves"};
    private static final String[] CANDIDATE_BLOCKS = {"air", "stone", "minecraft:diamond_ore", "minecraft:water",
            "minecraft:grass_block", "minecraft:cave_air"};

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void comparisonTotalsOfOffsetDumpsKeepTheirValues() throws IOException {
        Path baseline = write("a.bin", new ChunkDump.Header("overworld", 1337L, -4, 8), List.of(
                chunk(0, 0, 8, BASELINE_BLOCKS, 1), chunk(1, 0, 8, BASELINE_BLOCKS, 2), chunk(5, 5, 8, BASELINE_BLOCKS, 3)));
        Path candidate = write("b.bin", new ChunkDump.Header("overworld", 1337L, -2, 10), List.of(
                chunk(1, 0, 10, CANDIDATE_BLOCKS, 5), chunk(0, 0, 10, CANDIDATE_BLOCKS, 1), chunk(0, 0, 10, CANDIDATE_BLOCKS, 9)));

        GenerationDiff.Totals totals = GenerationDiff.compare(baseline, candidate);

        assertEquals("chunks=3/3 duplicates=0/1 common=2 only=1/0 positions=6144 identical=2394 nonAir=3619/117 columns=512 surface=33/1790/9 terrainSurface=76/1876/10 biomes=3072/1536 matrix=[[248, 326, 656, 329, 0], [361, 0, 110, 53, 0], [321, 65, 63, 64, 0], [346, 59, 115, 57, 0], [337, 59, 122, 59, 0]] baselineCategories=[3836, 577, 577, 577, 577] candidateCategories=[3890, 562, 1130, 562, 0] scores=[ChunkScore[chunkX=1, chunkZ=0, blockMismatches=1887, nonAirPositions=1817, nonAirMismatches=1761, surfaceDeltaSum=986, surfaceMaxDelta=9, biomeMismatches=1536], ChunkScore[chunkX=0, chunkZ=0, blockMismatches=1863, nonAirPositions=1802, nonAirMismatches=1741, surfaceDeltaSum=804, surfaceMaxDelta=8, biomeMismatches=0]]", describe(totals));
    }

    private static ChunkDump.ChunkSnapshot chunk(int chunkX, int chunkZ, int height, String[] palette, int salt) {
        char[] blocks = new char[256 * height];
        char[] biomes = new char[256 * height];
        for (int column = 0; column < 256; column++) {
            int surface = 2 + Math.floorMod(column * 7 + salt, height - 2);
            for (int y = 0; y < height; y++) {
                int index = column * height + y;
                int block = y < surface ? 1 + Math.floorMod(column + y * salt, palette.length - 1) : 0;
                blocks[index] = (char) block;
                biomes[index] = (char) Math.floorMod(column / 16 + y + salt, 2);
            }
        }
        return new ChunkDump.ChunkSnapshot(chunkX, chunkZ, height, palette, blocks,
                new String[]{"minecraft:plains", "forest"}, biomes);
    }

    private static String describe(GenerationDiff.Totals totals) {
        StringBuilder text = new StringBuilder();
        text.append("chunks=").append(totals.chunksBaseline).append('/').append(totals.chunksCandidate)
                .append(" duplicates=").append(totals.duplicateBaseline).append('/').append(totals.duplicateCandidate)
                .append(" common=").append(totals.commonChunks).append(" only=").append(totals.onlyBaseline).append('/').append(totals.onlyCandidate)
                .append(" positions=").append(totals.positions).append(" identical=").append(totals.identical)
                .append(" nonAir=").append(totals.nonAirPositions).append('/').append(totals.nonAirIdentical)
                .append(" columns=").append(totals.columns)
                .append(" surface=").append(totals.surfaceIdentical).append('/').append(totals.surfaceDeltaSum).append('/').append(totals.surfaceMaxDelta)
                .append(" terrainSurface=").append(totals.terrainSurfaceIdentical).append('/').append(totals.terrainSurfaceDeltaSum)
                .append('/').append(totals.terrainSurfaceMaxDelta)
                .append(" biomes=").append(totals.biomePositions).append('/').append(totals.biomeIdentical)
                .append(" matrix=").append(Arrays.deepToString(totals.matrix))
                .append(" baselineCategories=").append(Arrays.toString(totals.baselineCategoryCounts))
                .append(" candidateCategories=").append(Arrays.toString(totals.candidateCategoryCounts))
                .append(" scores=").append(totals.scores);
        return text.toString();
    }

    private Path write(String name, ChunkDump.Header header, List<ChunkDump.ChunkSnapshot> snapshots) throws IOException {
        Path file = folder.getRoot().toPath().resolve(name);
        try (ChunkDump.Writer writer = new ChunkDump.Writer(file, header)) {
            for (ChunkDump.ChunkSnapshot snapshot : snapshots) {
                writer.write(snapshot);
            }
        }
        return file;
    }
}
