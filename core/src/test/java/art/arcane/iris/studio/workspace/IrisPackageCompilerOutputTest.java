package art.arcane.iris.studio.workspace;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class IrisPackageCompilerOutputTest {
    private static final String PRETTY_PACKAGE_DIGEST = "5f439d4c05538b84fe560ccab5363690772cf85c2fb004c6eefa26e9f8eba167";
    private static final String MINIFIED_PACKAGE_DIGEST = "36102203b618d2f6fd186b0fbccd3ce31de42282afbb6eb283ba227c635ff44e";
    private static final String PACKAGE_ENTRIES = "biomes/forest.json,dimensions/main.json,entities/cow.json,"
            + "expressions/slope.json,generators/hills.json,loot/dimension-loot.json,loot/region-loot.json,"
            + "objects/rock.iob,objects/tree.iob,package.json,regions/plains.json,spawners/herd.json";
    // The package hash covers IrisObjectPlacement.hashCode(), which reaches identity hash codes, so it is not a
    // function of the pack's content and only its shape can be pinned.
    private static final String PACKAGE_HASH_FORMAT = "[0-9A-F]{64}";
    private static final byte[] TREE_OBJECT = {1, 2, 3, 4, 5};
    private static final byte[] ROCK_OBJECT = {9, 8, 7};

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void packageEntriesKeepTheirExactBytes() throws Exception {
        assertEquals(PRETTY_PACKAGE_DIGEST, compiledDigest(false));
    }

    @Test
    public void packageShipsEveryReachableResource() throws Exception {
        assertEquals(PACKAGE_ENTRIES, String.join(",", compile(false, false).keySet()));
    }

    @Test
    public void minifiedPackageEntriesKeepTheirExactBytes() throws Exception {
        assertEquals(MINIFIED_PACKAGE_DIGEST, compiledDigest(true));
    }

    @Test
    public void obfuscatedPackageShipsOneObjectPerRenamedPlacement() throws Exception {
        Map<String, byte[]> entries = compile(true, false);
        long objectFiles = entries.keySet().stream().filter(name -> name.startsWith("objects/")).count();

        assertEquals(2, objectFiles);
        assertTrue(entries.keySet().stream().noneMatch(name -> name.equals("objects/tree.iob")));
        String biome = new String(entries.get("biomes/forest.json"), StandardCharsets.UTF_8);
        entries.keySet().stream()
                .filter(name -> name.startsWith("objects/"))
                .map(name -> name.substring("objects/".length(), name.length() - ".iob".length()))
                .forEach(renamed -> assertTrue(renamed, biome.contains(renamed)));
    }

    private String compiledDigest(boolean minify) throws Exception {
        Map<String, byte[]> entries = compile(false, minify);
        JsonObject meta = JsonParser.parseString(new String(entries.get("package.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        meta.remove("time");
        assertTrue(meta.remove("hash").getAsString().matches(PACKAGE_HASH_FORMAT));
        entries.put("package.json", meta.toString().getBytes(StandardCharsets.UTF_8));
        return digest(entries);
    }

    private Map<String, byte[]> compile(boolean obfuscate, boolean minify) throws Exception {
        File pack = writeFixturePack();
        CompatTestPlatform platform = CompatTestPlatform.bind(temporary.newFolder("platform"), List.of());
        IrisSettings previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        File compiled;
        try {
            PackValidationResult validation = PackValidator.validateForPackaging(pack);
            assertTrue(validation.getBlockingErrors().toString(), validation.isLoadable());
            compiled = new IrisPackageCompiler(new IrisProject(pack)).compilePackage(mock(VolmitSender.class), obfuscate, minify);
        } finally {
            IrisSettings.settings = previousSettings;
            platform.unbind();
        }
        assertNotNull(compiled);
        return zipEntries(compiled.toPath());
    }

    private File writeFixturePack() throws IOException {
        File pack = temporary.newFolder("main");
        write(pack, "dimensions/main.json", """
                {"name":"Main","version":3,"regions":["plains"],"loot":{"tables":["dimension-loot"]},
                 "entitySpawners":["herd"]}""");
        write(pack, "regions/plains.json", """
                {"name":"Plains","landBiomes":["forest"],"loot":{"tables":["region-loot"]},
                 "objects":[{"place":["rock"],"chance":0.5}]}""");
        write(pack, "biomes/forest.json", """
                {"name":"Forest","generators":[{"generator":"hills","min":2,"max":9}],
                 "objects":[{"place":["tree","rock"],"density":2}]}""");
        write(pack, "generators/hills.json", "{\"zoom\":3.5}");
        write(pack, "expressions/slope.json", "{\"expression\":\"x*2\"}");
        write(pack, "loot/dimension-loot.json", "{\"name\":\"Dimension Loot\",\"rarity\":4,\"loot\":[{\"type\":\"minecraft:stick\",\"rarity\":2}]}");
        write(pack, "loot/region-loot.json", "{\"name\":\"Region Loot\",\"rarity\":7,\"loot\":[{\"type\":\"minecraft:apple\",\"minAmount\":1,\"maxAmount\":3}]}");
        write(pack, "spawners/herd.json", "{\"spawns\":[{\"entity\":\"cow\"}]}");
        write(pack, "entities/cow.json", "{\"type\":\"minecraft:cow\",\"loot\":{\"tables\":[\"region-loot\"]}}");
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
