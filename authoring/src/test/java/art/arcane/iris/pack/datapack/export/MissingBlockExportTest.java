package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MissingBlockExportTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform("nexo:marble", "minecraft:icicle", "minecraft:packed_ice");

    @Test
    public void aBlockOfAPluginIsReportedOncePerFileAndNeverWritten() throws Exception {
        WorldgenExportResult result = export(pack("nexo:marble", "{}"), "26.4.1");

        assertEquals(List.of(), filesWith(result.output(), "nexo:marble"));
        assertEquals(List.of(
                "BLOCK_STATE biomes/forest: Block 'nexo:marble' does not exist in Minecraft 26.4.1 and is not exported",
                "BLOCK_STATE dimensions/main: Block 'nexo:marble' does not exist in Minecraft 26.4.1 and exports as 'minecraft:stone'",
                "CUSTOM_BLOCK objects/rocks/boulder: Block 'nexo:marble' does not exist in Minecraft 26.4.1 and is not exported"), blocks(result));
    }

    @Test
    public void aBlockOfALaterVersionIsReplacedWithTheFallbackOfThePack() throws Exception {
        String fallbacks = "{\"minecraft:icicle\":\"minecraft:packed_ice\"}";

        WorldgenExportResult older = export(pack("minecraft:icicle", fallbacks), "26.3");
        WorldgenExportResult newer = export(pack("minecraft:icicle", fallbacks), "26.4.1");

        assertEquals(List.of(), filesWith(older.output(), "minecraft:icicle"));
        assertFalse(filesWith(older.output(), "minecraft:packed_ice").isEmpty());
        assertEquals(List.of(
                "BLOCK_STATE biomes/forest: Block 'minecraft:icicle' does not exist in Minecraft 26.3 and exports as 'minecraft:packed_ice'",
                "BLOCK_STATE dimensions/main: Block 'minecraft:icicle' does not exist in Minecraft 26.3 and exports as 'minecraft:packed_ice'",
                "BLOCK_STATE objects/rocks/boulder: Block 'minecraft:icicle' does not exist in Minecraft 26.3 and exports as 'minecraft:packed_ice'"),
                blocks(older));
        assertEquals(List.of(), blocks(newer));
        assertFalse(filesWith(newer.output(), "minecraft:icicle").isEmpty());
    }

    @Test
    public void aFileThePackLosesToAMissingBlockIsReported() throws Exception {
        for (Map.Entry<String, String> block : Map.of("oraxen:slate", "Block 'oraxen:slate' does not exist in Minecraft 26.4.1 and is not exported",
                "minecraft:slate_pillar", "Not exported, because block 'minecraft:slate_pillar' does not exist in Minecraft 26.4.1").entrySet()) {
            WorldgenExportResult result = export(pack(block.getKey(), "{}"), "26.4.1");

            assertEquals(List.of(), filesWith(result.output(), block.getKey()));
            assertEquals(Set.of("biomes/forest", "dimensions/main", "objects/rocks/boulder"), Set.copyOf(blockDiagnostics(result).stream()
                    .map(ExportDiagnostic::resource).toList()));
            assertTrue(blocks(result).toString(), blocks(result).contains("BLOCK_STATE biomes/forest: " + block.getValue()));
        }
    }

    @Test
    public void aBlockThatALayerLosesIsReported() throws Exception {
        File pack = temporaryFolder.newFolder();
        CompatTestPlatform.write(pack, "dimensions/" + ExportTestPacks.DIMENSION + ".json", "{\"regions\":[\"region\"]}");
        CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"plains\"]}");
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","layers":[{"palette":[{"block":"oraxen:slate"},{"block":"stone"}],"minHeight":1,"maxHeight":1}]}
                """);

        assertEquals(List.of("BLOCK_STATE biomes/plains: Block 'oraxen:slate' does not exist in Minecraft 26.4.1 and is not exported"),
                blocks(export(pack, "26.4.1")));
    }

    @Test
    public void recipesAndLayoutsReportTheirBlocks() throws Exception {
        for (String block : List.of("nexo:marble", "oraxen:slate")) {
            File pack = temporaryFolder.newFolder();
            CompatTestPlatform.write(pack, "dimensions/" + ExportTestPacks.DIMENSION + ".json", """
                    {"regions":["region"],"structures":[{"structures":["camp"],"spacing":8,"separation":4}]}
                    """);
            CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"plains\"]}");
            CompatTestPlatform.write(pack, "biomes/plains.json", """
                    {"name":"Plains","objects":[{"place":["procedural/shed"],"chance":0.5}]}
                    """);
            CompatTestPlatform.write(pack, "structures/camp.json", """
                    {"maxSizeChunks":3,"layout":{"site":{"pattern":"RING","count":[4,7],"radius":[8,14],"stray":2,
                     "objects":[{"place":["procedural/shed"]}],"center":[{"place":["procedural/shed"]}],
                     "path":{"palette":[{"block":"minecraft:cobblestone"},{"block":"%s"}]},"pathWidth":2}}}
                    """.formatted(block));
            CompatTestPlatform.write(pack, "procedural/shed.json", """
                    {"variants":3,"seed":4,"materials":[{"role":"wall","block":"minecraft:stone"},{"role":"beam","block":"%s"}],
                     "parts":[{"role":"wall","stem":{"length":[2,6],"radius":0.5}},{"role":"beam","stem":{"length":[2,6],"radius":1.5}}]}
                    """.formatted(block));

            WorldgenExportResult result = export(pack, "26.4.1");

            assertEquals(List.of(), filesWith(result.output(), block));
            String message = ": Block '" + block + "' does not exist in Minecraft 26.4.1 and is not exported";
            assertEquals(List.of("CUSTOM_BLOCK procedural/shed" + message, "CUSTOM_BLOCK structures/camp" + message), blocks(result));
        }
    }

    @Test
    public void aLayoutThatPlacesAnObjectReportsTheBlocksOfTheObject() throws Exception {
        for (String block : List.of("nexo:marble", "oraxen:slate")) {
            File pack = temporaryFolder.newFolder();
            CompatTestPlatform.write(pack, "dimensions/" + ExportTestPacks.DIMENSION + ".json", """
                    {"regions":["region"],"structures":[{"structures":["camp"],"spacing":8,"separation":4}]}
                    """);
            CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"plains\"]}");
            CompatTestPlatform.write(pack, "biomes/plains.json", "{\"name\":\"Plains\"}");
            CompatTestPlatform.write(pack, "structures/camp.json", """
                    {"maxSizeChunks":3,"layout":{"site":{"pattern":"RING","count":[4,7],"radius":[8,14],"stray":2,
                     "objects":[{"place":["rocks/boulder"]}],"center":[{"place":["rocks/boulder"]}]}}}
                    """);
            writeObject(pack, "minecraft:stone", block, "minecraft:dirt");

            WorldgenExportResult result = export(pack, "26.4.1");

            assertEquals(List.of(), filesWith(result.output(), block));
            assertEquals(block, List.of("CUSTOM_BLOCK structures/camp: Block '" + block + "' does not exist in Minecraft 26.4.1 and is not exported"),
                    blocks(result));
        }
    }

    private WorldgenExportResult export(File pack, String version) throws IOException {
        WorldgenExportResult result = WorldgenDatapackExporter.create().export(WorldgenExportRequest.builder()
                .pack(pack.toPath())
                .dimension(ExportTestPacks.DIMENSION)
                .version(version)
                .exportRoot(temporaryFolder.newFolder().toPath())
                .build(), stage -> {
        });
        assertTrue(result.message(), result.isSuccess());
        return result;
    }

    /** A pack that uses {@code block} for its rock, a biome layer, a decorator, an object and an edit of that object. */
    private File pack(String block, String fallbacks) throws IOException {
        File pack = temporaryFolder.newFolder();
        CompatTestPlatform.write(pack, "dimensions/" + ExportTestPacks.DIMENSION + ".json", """
                {"regions":["region"],"rockPalette":{"palette":[{"block":"%s"}]},"blockFallbacks":%s}
                """.formatted(block, fallbacks));
        CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"forest\",\"plains\"]}");
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["rocks/boulder"],"chance":0.5,"density":1}]}
                """);
        CompatTestPlatform.write(pack, "biomes/forest.json", """
                {"name":"Forest",
                 "layers":[{"palette":[{"block":"%1$s"},{"block":"stone"}],"minHeight":1,"maxHeight":1}],
                 "decorators":[{"palette":[{"block":"%1$s"},{"block":"cobblestone"}],"chance":0.5}],
                 "objects":[{"place":["rocks/boulder"],"chance":0.5,"density":1,
                    "edit":[{"find":[{"block":"dirt"}],"replace":{"palette":[{"block":"%1$s"},{"block":"stone"}]}}]}]}
                """.formatted(block));
        writeObject(pack, "minecraft:stone", "minecraft:dirt", block);
        return pack;
    }

    private static List<ExportDiagnostic> blockDiagnostics(WorldgenExportResult result) {
        Set<ExportLimit> limits = Set.of(ExportLimit.BLOCK_STATE, ExportLimit.CUSTOM_BLOCK);
        return result.diagnostics().stream().filter(diagnostic -> limits.contains(diagnostic.limit())).toList();
    }

    private static List<String> blocks(WorldgenExportResult result) {
        return blockDiagnostics(result).stream()
                .map(diagnostic -> diagnostic.limit() + " " + diagnostic.resource() + ": " + diagnostic.message())
                .sorted().toList();
    }

    private static List<String> filesWith(Path zip, String text) throws IOException {
        List<String> found = new ArrayList<>();
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            for (ZipEntry entry : Collections.list(archive.entries())) {
                byte[] bytes = archive.getInputStream(entry).readAllBytes();
                if (entry.getName().endsWith(".nbt")) {
                    bytes = new GZIPInputStream(new ByteArrayInputStream(bytes)).readAllBytes();
                }
                if (new String(bytes, StandardCharsets.UTF_8).contains(text)) {
                    found.add(entry.getName());
                }
            }
        }
        return found;
    }

    private static void writeObject(File pack, String... column) throws IOException {
        Path file = pack.toPath().resolve("objects/rocks/boulder.iob");
        Files.createDirectories(file.getParent());
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file.toFile()))) {
            out.writeInt(1);
            out.writeInt(column.length);
            out.writeInt(1);
            out.writeUTF("Iris V2 IOB;");
            out.writeShort(column.length);
            for (String entry : column) {
                out.writeUTF(entry);
            }
            out.writeInt(column.length);
            for (int index = 0; index < column.length; index++) {
                out.writeShort(0);
                out.writeShort(index - column.length / 2);
                out.writeShort(0);
                out.writeShort(index);
            }
            out.writeInt(0);
        }
    }
}
