package art.arcane.iris.studio.workspace;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.pack.PackReferences;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class IrisPackageCompilerTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private static final Set<String> COPIED = Set.of("structures", "jigsaw-pools", "jigsaw-pieces", "procedural", "objects", "loot");

    private IrisSettings previousSettings;
    private CompatTestPlatform platform;

    @Before
    public void bindPlatform() throws IOException {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        platform = CompatTestPlatform.bind(temporaryFolder.newFolder("data"),
                List.of("minecraft:air", "minecraft:stone", "minecraft:water", "minecraft:grass_block", "minecraft:dirt", "minecraft:chest"));
    }

    @After
    public void unbindPlatform() {
        platform.unbind();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void placedRecipesArePackagedWithEverythingTheyName() throws IOException {
        for (boolean obfuscate : new boolean[]{false, true}) {
            String name = "main-" + obfuscate;
            File archive = new IrisPackageCompiler(new IrisProject(pack(name))).compilePackage(mock(VolmitSender.class), obfuscate, true);
            Set<String> entries = entries(archive);

            assertTrue(entries.toString(), entries.containsAll(Set.of("procedural/house.json", "procedural/shed.json",
                    "loot/house.json", "loot/shed.json", "caves/shared/deep.json", "markers/villager.json", "spawners/village.json", "entities/villager.json", "entities/guard.json")));
            assertEquals(List.of(), PackValidator.validateForPackaging(unpacked(archive, name)).getBlockingErrors());
        }
    }

    /** Packages the pack in the folder that {@code IRIS_TEST_PACK} names and compares the archive with the pack's references. */
    @Test
    public void aWholePackIsPackagedWithEverythingItReaches() throws IOException {
        String folder = System.getenv("IRIS_TEST_PACK");
        Assume.assumeTrue("IRIS_TEST_PACK is not set", folder != null && !folder.isBlank());
        IrisPlatform bound = IrisPlatforms.get();
        new GameLikeBlocks().bind();
        doReturn(IrisPlatforms.get().registries()).when(bound).registries();
        IrisPlatforms.unbind();
        IrisPlatforms.bind(bound);
        File pack = new File(folder);
        File archive = new IrisPackageCompiler(new IrisProject(pack)).compilePackage(mock(VolmitSender.class), false, true);
        Set<String> entries = entries(archive);
        Set<String> missing = new TreeSet<>();
        Map<String, Integer> checked = new TreeMap<>();
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackReferences references = PackReferences.scan(data);
            Set<Reached> seen = new HashSet<>();
            Deque<Reached> open = new ArrayDeque<>(List.of(new Reached("dimensions/" + pack.getName(), false)));
            while (!open.isEmpty()) {
                Reached source = open.remove();
                for (PackReferences.Link link : references.uses(source.key())) {
                    String key = link.target().replaceFirst("#.*", "");
                    String type = key.substring(0, key.indexOf('/'));
                    Reached target = new Reached(key, type.equals("snippet") ? source.copied() : COPIED.contains(type));
                    if (!references.resources().contains(key) || !seen.add(target)) {
                        continue;
                    }
                    open.add(target);
                    if (target.copied() || type.equals("markers")) {
                        checked.merge(type, 1, Integer::sum);
                        if (!entries.contains(key + (type.equals("objects") ? ".iob" : ".json"))) {
                            missing.add(key + " of " + source.key());
                        }
                    }
                }
            }
        } finally {
            data.close();
        }

        System.out.println("PACKAGED " + checked);
        assertEquals("", String.join("\n", missing));
        assertTrue(checked.toString(), checked.getOrDefault("snippet", 0) > 0);
        assertEquals("", String.join("\n", PackValidator.validateForPackaging(unpacked(archive, pack.getName())).getBlockingErrors()));
    }

    private File unpacked(File archive, String name) throws IOException {
        Path folder = temporaryFolder.newFolder().toPath().resolve(name);
        try (ZipFile zip = new ZipFile(archive)) {
            for (ZipEntry entry : zip.stream().filter(entry -> !entry.isDirectory()).toList()) {
                Path file = folder.resolve(entry.getName());
                Files.createDirectories(file.getParent());
                try (InputStream content = zip.getInputStream(entry)) {
                    Files.copy(content, file);
                }
            }
        }
        return folder.toFile();
    }

    /** @param copied whether the file is written as it is; the settings of other files are written with their snippets filled in */
    private record Reached(String key, boolean copied) {
    }

    private File pack(String name) throws IOException {
        File pack = new File(temporaryFolder.newFolder(), name);
        String stone = "\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:stone\"}],\"parts\":[{\"role\":\"wall\",\"stem\":{\"length\":2,\"radius\":0.5}}]";
        CompatTestPlatform.write(pack, "dimensions/" + name + ".json", "{\"regions\":[\"region\"]}");
        CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"plains\"],\"caves\":[\"shared/deep\"]}");
        CompatTestPlatform.write(pack, "caves/shared/deep.json", "{\"noise\":{\"enabled\":true}}");
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["procedural/house"],"chance":0.5}],
                 "proceduralObjects":{"recipes":[{"place":["procedural/shed"],"chance":0.5,"loot":[{"name":"shed"}]}]}}
                """);
        CompatTestPlatform.write(pack, "procedural/house.json", "{\"variants\":2," + stone + ",\"decorations\":[{\"at\":\"GROUND\","
                + "\"block\":\"minecraft:chest\",\"loot\":[\"house\"],\"marker\":\"villager\"}]}");
        CompatTestPlatform.write(pack, "procedural/shed.json", "{\"variants\":2," + stone + "}");
        CompatTestPlatform.write(pack, "loot/house.json", "{\"name\":\"House\",\"loot\":[{\"type\":\"DIAMOND\"}]}");
        CompatTestPlatform.write(pack, "loot/shed.json", "{\"name\":\"Shed\",\"loot\":[{\"type\":\"DIAMOND\"}]}");
        CompatTestPlatform.write(pack, "markers/villager.json", "{\"spawners\":[\"village\"]}");
        CompatTestPlatform.write(pack, "spawners/village.json", "{\"initialSpawns\":[{\"entity\":\"villager\"},{\"entity\":\"guard\"}]}");
        CompatTestPlatform.write(pack, "entities/villager.json", "{\"type\":\"minecraft:villager\"}");
        CompatTestPlatform.write(pack, "entities/guard.json", "{\"type\":\"minecraft:villager\"}");
        return pack;
    }

    private static Set<String> entries(File archive) throws IOException {
        assertNotNull(archive);
        Set<String> names = new TreeSet<>();
        try (ZipFile zip = new ZipFile(archive)) {
            zip.stream().map(ZipEntry::getName).forEach(names::add);
        }
        return names;
    }
}
