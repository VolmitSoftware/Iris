package art.arcane.iris.pack.validation;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.iris.world.history.GenerationRegistryContract;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** One pack that names a mod everywhere it can. Without the mod it loads as the pack without the parts between { and } signs. */
public class PackWithoutItsModTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<String> MOD_BLOCKS = List.of("somemod:ore", "somemod:reed", "somemod:planks", "somemod:wheat");
    /** What stands between « and » needs the mod. */
    private static final Map<String, String> FILES = files();

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private IrisSettings previousSettings;

    @Before
    public void bindSettings() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
    }

    @After
    public void unbind() {
        CompatFixtures.unbind();
        IrisSettings.settings = previousSettings;
    }

    private static Map<String, String> files() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("dimensions/main.json", """
                {"name":"Main","regions":["main"],
                 "importedFeatures":{"disabled":["somemod:"],"disabledExact":["somemod:tall_reeds"],"biomeRules":[{"biomes":["somemod:grove"],"disabled":["somemod:reeds"]}]},
                 "importedStructures":{"disabled":["somemod:"]},
                 "deposits":["snippet/coal",«"snippet/mod",»"snippet/mixed"],
                 "ores":[«{"palette":{"palette":[{"block":"somemod:ore"}]}},»{"palette":{"palette":[{"block":"stone"}«,{"block":"somemod:ore"}»]}}]}""");
        files.put("snippet/deposit/coal.json", """
                {"palette":[{"block":"coal_ore"}]}""");
        files.put("snippet/deposit/mod.json", """
                {"palette":[{"block":"somemod:ore"}]}""");
        files.put("snippet/deposit/mixed.json", """
                [«{"palette":[{"block":"somemod:ore"}]},»{"palette":[{"block":"iron_ore","weight":4}«,{"block":"somemod:ore"}»]}]""");
        files.put("regions/main.json", """
                {"name":"Main","landBiomes":["plain","grove"],"seaBiomes":["plain"],"shoreBiomes":["plain"]}""");
        files.put("biomes/plain.json", """
                {"name":"Plain","layers":[{"palette":[{"block":"grass_block"}«,{"block":"somemod:planks"}»,{"block":"dirt"}]}«,{"palette":[{"block":"somemod:planks"}]}»],
                 «"wall":{"palette":[{"block":"somemod:planks"}]},»
                 "decorators":[«{"palette":[{"block":"somemod:reed"}]},»{"palette":[{"block":"short_grass"}]}],
                 "objects":[{"place":["trees/oak","trees/mod"],"edit":[«{"find":[{"block":"stone"}],"replace":{"palette":[{"block":"somemod:planks"}]}},»{"find":[{"block":"somemod:reed"}],"replace":{"palette":[{"block":"stone"}]}}]}]}""");
        files.put("biomes/grove.json", """
                {"name":"Grove","derivative":"somemod:grove"}""");
        files.put("entities/cow.json", """
                {"type":"minecraft:cow"}""");
        files.put("entities/beast.json", """
                {"type":"somemod:beast"}""");
        files.put("spawners/herd.json", """
                {"spawns":[{"entity":"cow"},{"entity":"beast"}]}""");
        files.put("loot/chest.json", """
                {"name":"Chest","loot":[{"type":"minecraft:diamond"}«,{"type":"somemod:gem"}»]}""");
        files.put("procedural/pillar.json", """
                {"materials":[{"role":"rock","palette":{"palette":[{"block":"stone"}«,{"block":"somemod:planks"}»]}«,"rules":[{"block":"somemod:reed"}]»}],
                 "parts":[{"role":"rock","box":{"width":2,"height":4,"depth":2}}]«,"decorations":[{"block":"somemod:reed"}]»}""");
        files.put("procedural/shed.json", """
                {"materials":[{"role":"wood","block":"somemod:planks"}],"parts":[{"role":"wood","box":{"width":2,"height":4,"depth":2}}]}""");
        files.put("structures/camp.json", """
                {"layout":{"themes":[{"name":"oak","materials":[{"role":"rock","block":"stone"}«,{"role":"wood","block":"somemod:planks"}»]}«,{"name":"mod","materials":[{"role":"rock","block":"somemod:planks"}]}»],
                 "site":{«"path":{"palette":[{"block":"somemod:planks"}]},»"center":[{"place":["procedural/pillar"«,"procedural/shed","trees/mod"»]}],"objects":[{"place":["trees/oak"]}«,{"place":["trees/mod"]}»]}}}""");
        return files;
    }

    private File pack(String name, boolean modParts) throws Exception {
        File pack = folder.newFolder(name);
        for (Map.Entry<String, String> file : FILES.entrySet()) {
            String text = file.getValue();
            CompatTestPlatform.write(pack, file.getKey(), modParts ? text.replaceAll("[«»]", "") : text.replaceAll("(?s)«.*?»", ""));
        }
        CompatTestPlatform.writeObject(pack, "trees/oak", "minecraft:oak_log");
        CompatTestPlatform.writeObject(pack, "trees/mod", "minecraft:oak_log", "somemod:reed");
        return pack;
    }

    private static CompatFixtures.FakeRegistries registries(boolean mod) {
        CompatFixtures.FakeRegistries registries = CompatFixtures.registries(mod ? new String[0] : MOD_BLOCKS.toArray(String[]::new));
        if (mod) {
            registries.items.add("somemod:gem");
            registries.entities.add("somemod:beast");
            registries.biomes.add("somemod:grove");
        }
        return registries;
    }

    /** Every file of the pack as it is generated from, by folder and key; what the gate left out is not in it. */
    private static Map<String, String> loaded(File pack) {
        return loaded(pack, Set.of());
    }

    /** @param absent what the server lacked when the world was made */
    private static Map<String, String> loaded(File pack, Set<String> absent) {
        IrisData data = IrisData.openRuntime(pack);
        try {
            data.bindGenerationRegistryContract(GenerationRegistryContract.fromDefinitions(
                    Map.of(new GenerationRegistryContract.PhysicalResourceKey("minecraft:block", "minecraft:stone"), "0".repeat(64)))
                    .withAbsentKeys(absent));
            Map<String, String> loaded = new TreeMap<>();
            for (ResourceLoader<? extends IrisRegistrant> loader : data.getLoaders().values()) {
                if (loader == data.getObjectLoader()) {
                    continue;
                }
                for (String key : loader.getPossibleKeys()) {
                    IrisRegistrant file = loader.load(key, false);
                    assertNotNull(loader.getFolderName() + "/" + key, file);
                    if (file instanceof IrisBiome biome) {
                        biome.getObjects().forEach(placement -> placement.evaluateCompat(data));
                    }
                    if (!file.isCompatExcluded()) {
                        loaded.put(loader.getFolderName() + "/" + key, JSON.toJson(file));
                    }
                }
            }
            return loaded;
        } finally {
            data.close();
        }
    }

    @Test
    public void withoutTheModExactlyItsPartsAreGone() throws Exception {
        CompatFixtures.bind(registries(false));

        Map<String, String> without = loaded(pack("without", true));

        Map<String, String> expected = loaded(pack("expected", false));
        assertEquals(expected.keySet(), without.keySet());
        assertFalse(without.containsKey("biomes/grove") || without.containsKey("entities/beast") || without.containsKey("procedural/shed"));
        expected.remove("structures/camp");
        expected.forEach((file, json) -> assertEquals(file, json, without.get(file)));
        assertTrue(without.get("structures/camp"), without.get("structures/camp").contains("procedural/pillar"));
        assertFalse(without.get("structures/camp"), without.get("structures/camp").contains("somemod"));
        assertFalse(without.get("structures/camp"), without.get("structures/camp").contains("trees/mod"));
    }

    @Test
    public void withTheModNothingIsGone() throws Exception {
        CompatFixtures.bind(registries(true));
        File pack = pack("with", true);
        IrisData data = IrisData.openRuntime(pack);
        try {
            loaded(pack);
            for (ResourceLoader<? extends IrisRegistrant> loader : data.getLoaders().values()) {
                for (String key : loader.getPossibleKeys()) {
                    assertFalse(key, loader.load(key, false).isCompatExcluded());
                }
            }
            assertEquals(List.of(), data.getCompatReport().findings());
        } finally {
            data.close();
        }
    }

    @Test
    public void aModThatComesLaterDoesNotChangeTheLandOfAWorld() throws Exception {
        File pack = pack("world", true);
        CompatFixtures.bind(registries(false));
        Map<String, String> before = loaded(pack);
        CompatFixtures.bind(registries(true));

        Map<String, String> after = loaded(pack, Set.of("somemod:ore", "somemod:reed", "somemod:planks", "somemod:wheat",
                "somemod:beast", "somemod:grove", "somemod:gem"));

        assertTrue(after.remove("loot/chest").contains("somemod:gem"));
        assertFalse(before.remove("loot/chest").contains("somemod:gem"));
        assertEquals(before, after);
        assertTrue(loaded(pack).containsKey("biomes/grove"));
    }

    @Test
    public void theAbsentContentHasToBeKnownBeforeThePackIsRead() throws Exception {
        CompatFixtures.FakeRegistries registries = registries(true);
        registries.missingBlocks.add("othermod:marsh");
        CompatFixtures.bind(registries);
        IrisData data = IrisData.openRuntime(pack("late", true));
        try {
            data.getBiomeLoader().load("grove", false);
            GenerationRegistryContract contract = GenerationRegistryContract.fromDefinitions(
                    Map.of(new GenerationRegistryContract.PhysicalResourceKey("minecraft:block", "minecraft:stone"), "0".repeat(64)));

            assertThrows(IllegalStateException.class, () -> data.bindGenerationRegistryContract(contract.withAbsentKeys(Set.of("somemod:grove"))));
            data.bindGenerationRegistryContract(contract.withAbsentKeys(Set.of("othermod:marsh")));
        } finally {
            data.close();
        }
    }

    @Test
    public void thePoolsKeepTheirNeighboursAndThePackLoads() throws Exception {
        CompatFixtures.bind(registries(false));
        File pack = pack("validated", true);
        IrisData data = IrisData.openRuntime(pack);
        try {
            IrisObjectPlacement trees = data.getBiomeLoader().load("plain", false).getObjects().getFirst();
            assertEquals(List.of("trees/oak", "trees/mod"), trees.compatPlace(data));
            assertEquals(1, trees.getEdit().size());
            assertEquals(1, data.getSpawnerLoader().load("herd", false).getSpawns().size());
        } finally {
            data.close();
        }

        PackValidationResult result = PackValidator.validate(pack);

        // The test platform has no structure registry to check the names of native structures against.
        assertEquals(List.of(), result.getBlockingErrors().stream().filter(error -> !error.contains("structure registry hooks")).toList());
        Set<String> keys = result.getCompatFindings().stream().map(CompatFinding::key).collect(Collectors.toSet());
        assertTrue(keys.toString(), keys.containsAll(Set.of("somemod:ore", "somemod:reed", "somemod:planks", "somemod:gem", "somemod:beast", "somemod:grove")));
        assertTrue(result.getCompatFindings().stream().noneMatch(finding -> finding.key().startsWith("minecraft:")));
    }
}
