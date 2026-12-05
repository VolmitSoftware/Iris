package art.arcane.iris.modded.command;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.testsupport.CompatTestPlatform;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;

public class ModdedStudioPackageCompilerTest {
    private static final byte[] TREE_OBJECT = {1, 2, 3, 4, 5};
    private static final byte[] ROCK_OBJECT = {9, 8, 7};

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void packageKeepsItsEntriesAndBytes() throws Exception {
        assertEquals("biomes/forest.json,dimensions/main.json,entities/cow.json,entities/villager.json,expressions/slope.json,generators/hills.json,loot/cow-loot.json,loot/dimension-loot.json,loot/region-loot.json,markers/camp.json,objects/rock.iob,objects/tree.iob,regions/plains.json,spawners/campfire.json,spawners/herd.json meta={\"hash\":\"7D3FE7A1124A2AE122149643DD6C66D544A1D42B6436D2E273315AEC77DF8CFA\",\"version\":3} digest=96a8324cdae167b14860f7cba764ada318277cd503734f9d862ff67b8937af5a", describe(compile()));
    }

    private Map<String, byte[]> compile() throws Exception {
        File pack = writeFixturePack();
        File exports = temporary.newFolder("exports");
        CompatTestPlatform platform = CompatTestPlatform.bind(temporary.newFolder("platform"), List.of());
        IrisSettings previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        try {
            File compiled = ModdedStudioPackageCompiler.compilePackage(pack, "main", exports);
            assertEquals(new File(exports, "main.iris"), compiled);
            return zipEntries(compiled.toPath());
        } finally {
            IrisSettings.settings = previousSettings;
            platform.unbind();
        }
    }

    private static String describe(Map<String, byte[]> entries) throws NoSuchAlgorithmException {
        JsonObject meta = JsonParser.parseString(new String(entries.remove("package.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        meta.remove("time");
        return String.join(",", entries.keySet()) + " meta=" + meta + " digest=" + digest(entries);
    }

    private File writeFixturePack() throws IOException {
        File pack = temporary.newFolder("main");
        write(pack, "dimensions/main.json", """
                {"name":"Main","version":3,"regions":["plains"],"loot":{"tables":["dimension-loot"]},
                 "entitySpawners":["herd"]}""");
        write(pack, "regions/plains.json", """
                {"name":"Plains","landBiomes":["forest"],"loot":{"tables":["region-loot"]},
                 "objects":[{"place":["rock"],"chance":0.5,"markers":[{"marker":"camp"}]}]}""");
        write(pack, "biomes/forest.json", """
                {"name":"Forest","generators":[{"generator":"hills","min":2,"max":9}],
                 "objects":[{"place":["tree","rock"],"density":2}],"entitySpawners":["herd"]}""");
        write(pack, "biomes/unused.json", "{\"name\":\"Unused\"}");
        write(pack, "generators/hills.json", "{\"zoom\":3.5}");
        write(pack, "expressions/slope.json", "{\"expression\":\"x*2\"}");
        write(pack, "loot/dimension-loot.json", "{\"name\":\"Dimension Loot\",\"rarity\":4,\"loot\":[{\"type\":\"minecraft:stick\",\"rarity\":2}]}");
        write(pack, "loot/region-loot.json", "{\"name\":\"Region Loot\",\"rarity\":7,\"loot\":[{\"type\":\"minecraft:apple\",\"minAmount\":1,\"maxAmount\":3}]}");
        write(pack, "loot/cow-loot.json", "{\"name\":\"Cow Loot\",\"loot\":[{\"type\":\"minecraft:leather\"}]}");
        write(pack, "spawners/herd.json", "{\"spawns\":[{\"entity\":\"cow\"}]}");
        write(pack, "spawners/campfire.json", "{\"initialSpawns\":[{\"entity\":\"villager\"}]}");
        write(pack, "markers/camp.json", "{\"spawners\":[\"campfire\"]}");
        write(pack, "entities/cow.json", "{\"type\":\"minecraft:cow\",\"loot\":{\"tables\":[\"cow-loot\"]}}");
        write(pack, "entities/villager.json", "{\"type\":\"minecraft:villager\"}");
        Path objects = pack.toPath().resolve("objects");
        Files.createDirectories(objects);
        Files.write(objects.resolve("tree.iob"), TREE_OBJECT);
        Files.write(objects.resolve("rock.iob"), ROCK_OBJECT);
        return pack;
    }

    private static void write(File root, String relative, String content) throws IOException {
        Path path = root.toPath().resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> zipEntries(Path archive) throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();
        try (ZipInputStream input = new ZipInputStream(Files.newInputStream(archive))) {
            for (ZipEntry entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        }
        return entries;
    }

    private static String digest(Map<String, byte[]> entries) throws NoSuchAlgorithmException {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        entries.forEach((name, bytes) -> {
            sha256.update(name.getBytes(StandardCharsets.UTF_8));
            sha256.update((byte) 0);
            sha256.update(bytes);
        });
        return HexFormat.of().formatHex(sha256.digest());
    }
}
