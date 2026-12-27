package art.arcane.iris.world.history;

import org.junit.Test;

import java.io.IOException;
import java.io.UTFDataFormatException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class NativeTerrainReceiptTest {
    @Test
    public void completeAndBoundaryChunksComeBackUnchanged() throws Exception {
        for (boolean boundary : new boolean[]{false, true}) {
            SavedTerrainChunk chunk = chunk(boundary);
            String epoch = "epoch-\u0000-é-水-\ud83c\udf32";
            NativeTerrainReceipt.Decoded decoded = NativeTerrainReceipt.decode(
                    NativeTerrainReceipt.encode(chunk, 7, epoch), "minecraft:noise");
            assertEquals(7, decoded.activationId());
            assertEquals(epoch, decoded.epochId());
            assertEquals(-2, decoded.terrain().chunkX());
            assertEquals(3, decoded.terrain().chunkZ());
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    assertEquals(chunk.hasColumn(x, z), decoded.terrain().hasColumn(x, z));
                    if (chunk.hasColumn(x, z)) {
                        assertSameColumn(chunk.column(-32 + x, 48 + z), decoded.terrain().column(-32 + x, 48 + z));
                    }
                }
            }
        }
    }

    @Test
    public void columnsWithoutARiverOrRoofAndBelowZeroComeBackUnchanged() throws Exception {
        BoundaryColumnGeometry.Voxel lava = new BoundaryColumnGeometry.Voxel("minecraft:lava[level=0]",
                BoundaryColumnGeometry.Phase.FLUID, "minecraft:lava[level=0]", false);
        BoundaryColumnGeometry.Voxel stone = new BoundaryColumnGeometry.Voxel("minecraft:stone",
                BoundaryColumnGeometry.Phase.SOLID, "", false);
        List<TerrainBoundarySignature> columns = new ArrayList<>();
        for (int index = 0; index < 256; index++) {
            columns.add(new TerrainBoundarySignature(new TerrainBoundarySignature.Column(index / 16, index % 16, 4095, 0,
                    index % 2 == 0 ? OptionalInt.empty() : OptionalInt.of(0), index % 3 == 0 ? OptionalInt.empty() : OptionalInt.of(4000)),
                    new TerrainBoundarySignature.Samples(new TerrainBoundarySignature.VerticalLayout(-2048, 4, 1024),
                            new TerrainBoundarySignature.BiomeEncoding(List.of("iris:unused", "iris:used"), filled(1024, (short) 1))),
                    index % 5 == 0 ? BoundaryColumnGeometry.empty()
                            : new BoundaryColumnGeometry(-2048, List.of(stone, lava), new int[]{1, 200, 4096}, new short[]{1, 0, 1})));
        }
        SavedTerrainChunk chunk = new SavedTerrainChunk(0, 0, "minecraft:noise", columns);
        SavedTerrainChunk restored = NativeTerrainReceipt.decode(NativeTerrainReceipt.encode(chunk, 0, "epoch"), "minecraft:noise").terrain();
        for (int index = 0; index < 256; index++) {
            assertSameColumn(columns.get(index), restored.column(index / 16, index % 16));
        }
    }

    @Test
    public void oneThreadWritesTheSameChunkTheSameWayEveryTime() throws Exception {
        byte[] complete = NativeTerrainReceipt.encode(chunk(false), 1, "epoch");
        byte[] boundary = NativeTerrainReceipt.encode(chunk(true), 1, "epoch");
        for (int round = 0; round < 3; round++) {
            assertArrayEquals(complete, NativeTerrainReceipt.encode(chunk(false), 1, "epoch"));
            assertArrayEquals(boundary, NativeTerrainReceipt.encode(chunk(true), 1, "epoch"));
        }
    }

    @Test
    public void aTextIsStoredOnceHoweverManyColumnsUseIt() throws Exception {
        String biome = "iris:" + incompressible(4_000);
        int once = NativeTerrainReceipt.encode(repeated(biome, 1), 1, "epoch").length;
        int everywhere = NativeTerrainReceipt.encode(repeated(biome, 256), 1, "epoch").length;
        assertTrue("A chunk with one text takes " + everywhere + " bytes, one column " + once, everywhere < once + 1_024);
    }

    @Test
    public void manyLongTextsComeBackUnchanged() throws Exception {
        for (int padding : new int[]{0, 300}) {
            List<String> keys = new ArrayList<>(300);
            for (int index = 0; index < 300; index++) {
                keys.add("iris:" + index + "-é-水-\u0000-\ud83c\udf32-\ud800-\udc00-" + "x".repeat(padding));
            }
            for (int index = 0; index < 300; index++) {
                keys.add(keys.getFirst());
            }
            TerrainBoundarySignature restored = NativeTerrainReceipt.decode(
                    NativeTerrainReceipt.encode(biomeChunk(keys), 9, "epoch"), "minecraft:noise").terrain().column(0, 0);
            for (int index = 0; index < keys.size() * 2; index++) {
                assertEquals(keys.get(index % keys.size()), restored.biomeAtSample(index));
            }
        }
    }

    @Test
    public void theLongestTextFitsAndALongerOneIsRefused() throws Exception {
        for (String key : List.of("a".repeat(65_535), "é".repeat(32_767) + "a")) {
            assertEquals(key, NativeTerrainReceipt.decode(NativeTerrainReceipt.encode(biomeChunk(List.of(key)), 9, "epoch"),
                    "minecraft:noise").terrain().column(0, 0).biomeAtSample(0));
        }
        for (String key : List.of("a".repeat(65_536), "é".repeat(32_768), "\u0000".repeat(32_768))) {
            assertThrows(UTFDataFormatException.class, () -> NativeTerrainReceipt.encode(biomeChunk(List.of(key)), 9, "epoch"));
        }
    }

    @Test
    public void aCutOrDamagedReceiptIsRefused() throws Exception {
        byte[] receipt = NativeTerrainReceipt.encode(chunk(true), 7, "epoch");
        for (int length = 0; length < receipt.length; length++) {
            byte[] cut = Arrays.copyOf(receipt, length);
            assertThrows(IOException.class, () -> NativeTerrainReceipt.decode(cut, "minecraft:noise"));
        }
        int refused = 0;
        for (int index = 0; index < receipt.length; index++) {
            byte[] damaged = receipt.clone();
            damaged[index] ^= 0x10;
            try {
                // Unused bits at the end of the compressed data change nothing.
                NativeTerrainReceipt.Decoded decoded = NativeTerrainReceipt.decode(damaged, "minecraft:noise");
                assertArrayEquals("Byte " + index, receipt, NativeTerrainReceipt.encode(decoded.terrain(), decoded.activationId(), decoded.epochId()));
            } catch (IOException expected) {
                refused++;
            }
        }
        assertTrue(refused + " of " + receipt.length, refused >= receipt.length - 2);
        byte[] longer = Arrays.copyOf(receipt, receipt.length + 1);
        assertThrows(IOException.class, () -> NativeTerrainReceipt.decode(longer, "minecraft:noise"));
    }

    private static void assertSameColumn(TerrainBoundarySignature expected, TerrainBoundarySignature actual) {
        assertEquals(expected.column(), actual.column());
        assertEquals(expected.samples(), actual.samples());
        assertEquals(expected.geometry(), actual.geometry());
    }

    private static short[] filled(int length, short value) {
        short[] values = new short[length];
        Arrays.fill(values, value);
        return values;
    }

    private static String incompressible(int length) {
        Random random = new Random(11L);
        StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append((char) ('!' + random.nextInt(94)));
        }
        return text.toString();
    }

    private static SavedTerrainChunk repeated(String biome, int count) {
        List<TerrainBoundarySignature> columns = new ArrayList<>(256);
        for (int index = 0; index < 256; index++) {
            columns.add(index >= count ? null : new TerrainBoundarySignature(new TerrainBoundarySignature.Column(index / 16, index % 16, 1, 1,
                    OptionalInt.empty(), OptionalInt.empty()),
                    new TerrainBoundarySignature.Samples(new TerrainBoundarySignature.VerticalLayout(0, 4, 4),
                            new TerrainBoundarySignature.BiomeEncoding(List.of(biome), new short[4])), BoundaryColumnGeometry.empty()));
        }
        return new SavedTerrainChunk(0, 0, "minecraft:noise", columns);
    }

    private static SavedTerrainChunk biomeChunk(List<String> keys) {
        List<TerrainBoundarySignature> columns = new ArrayList<>(256);
        short[] samples = new short[keys.size() * 2];
        for (int index = 0; index < samples.length; index++) {
            samples[index] = (short) (index % keys.size());
        }
        BoundaryColumnGeometry geometry = new BoundaryColumnGeometry(0,
                List.of(new BoundaryColumnGeometry.Voxel("minecraft:stone", BoundaryColumnGeometry.Phase.SOLID, "", false)),
                new int[]{samples.length * 4}, new short[]{0});
        columns.add(new TerrainBoundarySignature(new TerrainBoundarySignature.Column(0, 0, 1, 1,
                OptionalInt.empty(), OptionalInt.empty()),
                new TerrainBoundarySignature.Samples(new TerrainBoundarySignature.VerticalLayout(0, 4, samples.length),
                        new TerrainBoundarySignature.BiomeEncoding(keys, samples)), geometry));
        for (int index = 1; index < 256; index++) {
            columns.add(null);
        }
        return new SavedTerrainChunk(0, 0, "minecraft:noise", columns);
    }

    private static SavedTerrainChunk chunk(boolean boundary) {
        List<TerrainBoundarySignature> columns = new ArrayList<>(256);
        List<BoundaryColumnGeometry.Voxel> palette = List.of(
                new BoundaryColumnGeometry.Voxel("minecraft:stone", BoundaryColumnGeometry.Phase.SOLID, "", false),
                new BoundaryColumnGeometry.Voxel("minecraft:water[level=0]", BoundaryColumnGeometry.Phase.FLUID,
                        "minecraft:water[level=0]", false),
                new BoundaryColumnGeometry.Voxel("minecraft:air", BoundaryColumnGeometry.Phase.AIR, "", false),
                new BoundaryColumnGeometry.Voxel("minecraft:oak_log[axis=y]", BoundaryColumnGeometry.Phase.SOLID, "", true));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (boundary && x != 0 && x != 15 && z != 0 && z != 15) {
                    columns.add(null);
                    continue;
                }
                short[] biomes = new short[96];
                for (int index = 0; index < biomes.length; index++) {
                    biomes[index] = (short) ((index / 8 + x + z) % 3);
                }
                BoundaryColumnGeometry geometry = new BoundaryColumnGeometry(-64, palette,
                        new int[]{128 + z, 176 + x, 260 + z, 384}, new short[]{0, 1, 3, 2});
                columns.add(new TerrainBoundarySignature(new TerrainBoundarySignature.Column(-32 + x, 48 + z,
                        259 + z, 259 + z, OptionalInt.empty(), OptionalInt.of(4)),
                        new TerrainBoundarySignature.Samples(new TerrainBoundarySignature.VerticalLayout(-64, 4, 96),
                                new TerrainBoundarySignature.BiomeEncoding(
                                        List.of("minecraft:plains", "iris:水-é-\u0000", "iris:cave-\ud83c\udf32"), biomes)),
                        geometry));
            }
        }
        return new SavedTerrainChunk(-2, 3, "minecraft:noise", columns);
    }
}
