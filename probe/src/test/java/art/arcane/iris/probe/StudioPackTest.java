package art.arcane.iris.probe;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import com.google.gson.JsonParser;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public final class StudioPackTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final TreeMap<String, StudioPack.Resource> files = new TreeMap<>();
    private String blocks;
    private String water;

    @Before
    public void writePack() {
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"]}");
        write("dimensions/other.json", "{\"regions\":[\"islands\"]}");
        write("regions/hills.json", "{\"name\":\"Hills\",\"landBiomes\":[\"warm/forest\"],\"color\":\"#00ff00\"}");
        write("regions/islands.json", "{}");
        write("biomes/warm/forest.json", """
                {"generators":[{"generator":"flat"}],"layers":[{"palette":[{"block":"dirt"}]}],
                 "objects":[{"place":["oak","procedural/fir#2"]}],"decorators":["snippet/decorator/moss"]}""");
        write("biomes/lake.json", "{\"objects\":[{\"place\":[\"birch\"]}]}");
        write("generators/flat.json", "{\"zoom\":1}");
        write("generators/default.json", "{}");
        write("snippet/decorator/moss.json", "{\"objects\":[\"stone\"]}");
        write("objects/oak.iob", "oak");
        write("objects/stone.iob", "stone");
        write("objects/birch.iob", "birch");
        write("doors/oak.json", "{}");
        write("procedural/fir.json", "{}");
        write("entities/bear.json", "{}");
        keep();
    }

    private void write(String name, String text) {
        files.put(name, StudioPack.Resource.read(name, text.getBytes(StandardCharsets.UTF_8)));
    }

    private void keep() {
        blocks = new StudioPack(files).blocks("overworld", Set.of());
        water = new StudioPack(files).water("overworld");
    }

    private void assertChanges(String what, boolean blocksChange, boolean waterChanges) {
        String oldBlocks = blocks;
        String oldWater = water;
        keep();
        assertEquals("the blocks after " + what, blocksChange, !oldBlocks.equals(blocks));
        assertEquals("the water after " + what, waterChanges, !oldWater.equals(water));
    }

    @Test
    public void namesColorsAndPlayShapeNothing() {
        write("regions/hills.json", "{\"name\":\"Coast\",\"landBiomes\":[\"warm/forest\"],\"color\":\"#ff0000\",\"effects\":[{}],\"loot\":{}}");
        assertChanges("a new color, name and effect", false, false);
        write("entities/bear.json", "{\"type\":\"wolf\"}");
        write("loot/chest.json", "{}");
        write("spawners/night.json", "{}");
        assertChanges("a creature", false, false);
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"],\"entitySpawners\":[\"night\"]}");
        assertChanges("a spawner", false, false);
    }

    @Test
    public void onlyTheLengthOfARegionsNameSeedsShores() {
        write("regions/hills.json", "{\"name\":\"Mountains\",\"landBiomes\":[\"warm/forest\"],\"color\":\"#00ff00\"}");
        assertChanges("a longer name of a region", true, true);
        write("biomes/warm/forest.json", """
                {"name":"A forest","generators":[{"generator":"flat"}],"layers":[{"palette":[{"block":"dirt"}]}],
                 "objects":[{"place":["oak","procedural/fir#2"]}],"decorators":["snippet/decorator/moss"]}""");
        write("dimensions/overworld.json", "{\"name\":\"Our world\",\"regions\":[\"hills\"]}");
        assertChanges("the name of a biome and a dimension", false, false);
    }

    @Test
    public void aFileThatIrisCannotReadIsAnotherOne() {
        String region = "{\"name\":\"Hills\",\"landBiomes\":[\"warm/forest\"],\"color\":%s,\"effects\":%s}";
        write("regions/hills.json", region.formatted("\"#00ff00\"", "[]"));
        assertChanges("effects", false, false);
        write("regions/hills.json", region.formatted("{\"r\":1}", "[]"));
        assertChanges("a color of the wrong type", true, true);
        write("regions/hills.json", region.formatted("\"#ff0000\"", "{}"));
        assertChanges("effects of the wrong type", true, true);
        write("regions/hills.json", region.formatted("\"#ff0000\"", "[{\"chance\":\"often\"}]"));
        assertChanges("an effect of the wrong type, which Iris replaces", true, true);
        write("regions/hills.json", region.formatted("\"#ff0000\"", "[],\"effects\":[]"));
        assertChanges("a setting that is there twice", true, true);
    }

    /** Asks Iris itself about every setting that shapes nothing, with values of every type. */
    @Test
    public void knowsWhichValuesIrisReads() throws Exception {
        Path pack = folder.newFolder("pack").toPath();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.adoptWorkspace(folder.newFolder("runtime"), pack.toFile(), "none", "[test]")) {
            IrisData data = IrisData.openRuntime(workspace.pack());
            int refused = 0;
            for (ResourceLoader<?> loader : List.of(data.getBiomeLoader(), data.getRegionLoader(), data.getDimensionLoader())) {
                Class<?> type = StudioPack.DESCRIBED_FOLDERS.get(loader.getFolderName());
                Path file = Files.createDirectory(pack.resolve(loader.getFolderName())).resolve("one.json");
                for (Field field : type.getDeclaredFields()) {
                    if (!field.getName().equals("name") && !StudioPack.PLAY_SETTINGS.contains(field.getName())) {
                        continue;
                    }
                    for (String value : List.of("\"night\"", "3", "true", "null", "{}", "[]", "[\"night\"]", "[3]", "[{}]", "[[]]", "[null]",
                            "{\"tables\":3}", "{\"mode\":\"LOUD\"}", "[{\"chance\":\"often\"}]", "[{\"blocks\":\"stone\"}]")) {
                        Files.writeString(file, "{\"" + field.getName() + "\":" + value + "}");
                        loader.clearCache();
                        boolean loads = loader.load("one", false) != null;
                        refused += loads ? 0 : 1;
                        assertEquals(loader.getFolderName() + " " + field.getName() + " " + value, loads,
                                IrisData.canRead(field.getGenericType(), JsonParser.parseString(value)));
                    }
                }
            }
            assertTrue(refused > 20);
            data.close();
            RealPackProbeSupport.drainReported();
        }
    }

    @Test
    public void theCheckReadsEverything() {
        Set<String> contents = new HashSet<>();
        contents.add(new StudioPack(files).content());
        write("regions/hills.json", "{\"name\":\"Hills\",\"landBiomes\":[\"warm/forest\"],\"color\":\"#00ff01\"}");
        contents.add(new StudioPack(files).content());
        write("loot/chest.json", "{}");
        contents.add(new StudioPack(files).content());
        assertEquals(3, contents.size());
    }

    @Test
    public void onlyCountsWhatTheDimensionLeadsTo() {
        write("biomes/lake.json", "{\"objects\":[]}");
        write("objects/birch.iob", "willow");
        write("dimensions/other.json", "{\"regions\":[]}");
        write("biomes/new.json", "{}");
        assertChanges("resources nobody uses", false, false);
        write("regions/hills.json", "{\"name\":\"Hills\",\"landBiomes\":[\"warm/forest\",\"Lake\"]}");
        write("biomes/lake.json", "{\"objects\":[{\"place\":[\"birch\"]}]}");
        assertChanges("a biome in use", true, true);
        write("objects/birch.iob", "birch");
        assertChanges("an object of that biome", true, false);
    }

    @Test
    public void countsWhatAViewAskedForBesideTheDimension() {
        Set<String> asked = Set.of("biomes/lake");
        String before = new StudioPack(files).blocks("overworld", asked);
        assertNotEquals(blocks, before);
        write("objects/birch.iob", "willow");
        assertNotEquals(before, new StudioPack(files).blocks("overworld", asked));
        assertChanges("an object nobody uses", false, false);
    }

    @Test
    public void whatLiesOnTheLandLeavesItsWaterAlone() {
        write("objects/oak.iob", "willow");
        assertChanges("an object", true, false);
        write("procedural/fir.json", "{\"variants\":3}");
        assertChanges("a recipe", true, false);
        write("biomes/warm/forest.json", """
                {"generators":[{"generator":"flat"}],"layers":[{"palette":[{"block":"sand"}]}],
                 "objects":[{"place":["oak","procedural/fir#2"]}],"decorators":["snippet/decorator/moss"]}""");
        assertChanges("a layer", true, false);
    }

    @Test
    public void whatShapesTheLandShapesBoth() {
        write("generators/flat.json", "{\"zoom\":2}");
        assertChanges("a generator", true, true);
        write("generators/default.json", "{\"zoom\":2}");
        assertChanges("the generator behind every reference that is left out", true, true);
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"],\"fluidHeight\":50}");
        assertChanges("a dimension", true, true);
        write("doors/oak.json", "{\"doors\":[]}");
        assertChanges("the doors of an object", true, true);
        write("biomes/warm/forest.json", "{\"generators\":");
        assertChanges("an unreadable biome", true, true);
    }

    @Test
    public void whatIrisReadsWithoutAKeyAlwaysCounts() {
        write("snippet/decorator/moss.json", "{\"objects\":[\"stone\"],\"min\":1}");
        assertChanges("a snippet", true, true);
        write("objects/stone.iob", "rock");
        assertChanges("an object of a snippet", true, false);
        write("blocks/lamp.json", "{}");
        assertChanges("a block", true, true);
        write("weather/rain.json", "{}");
        assertChanges("a folder this version does not know", true, true);
        write("land/hills/world.land", "{\"packs\":[]}");
        assertChanges("the land of another dimension", true, true);
    }

    @Test
    public void noticesObjectsOnceLandmarksFitThem() {
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"],\"landmarks\":[{}]}");
        assertChanges("a landmark", true, true);
        write("objects/oak.iob", "birch");
        assertChanges("an object of a landmark", true, true);
    }

    @Test
    public void findsAFileWhoseNameGoesOnBehindItsKey() {
        files.remove("generators/flat.json");
        keep();
        write("generators/flat.old.json", "{\"zoom\":3}");
        assertChanges("the only file for the key", true, true);
    }

    @Test
    public void aBlockOfAModCountsWhereverItIsNamed() {
        write("biomes/lake.json", "{\"layers\":[{\"palette\":[{\"block\":\"create:limestone\"}]}]}");
        assertChanges("a block of a mod", true, false);
        assertTrue(new StudioPack(files).modded().contains("create:limestone"));
    }

    @Test
    public void theDimensionPartsTwoWorldsOfOnePack() {
        assertNotEquals(blocks, new StudioPack(files).blocks("other", Set.of()));
    }

    @Test
    public void namesFoldersAndSettingsThatIrisHas() throws Exception {
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.adoptWorkspace(folder.newFolder("runtime"), folder.newFolder("pack"), "none", "[test]")) {
            IrisData data = IrisData.openRuntime(workspace.pack());
            Set<String> loaded = data.getLoaders().values().stream().map(ResourceLoader::getFolderName).collect(Collectors.toSet());
            Set<String> known = new HashSet<>(StudioPack.KEYED_FOLDERS);
            known.addAll(StudioPack.PLAY_FOLDERS);
            loaded.removeAll(Set.of("blocks", "mods"));
            assertEquals(loaded, known);
            assertTrue(known.containsAll(StudioPack.LAID_FOLDERS));
            data.close();
        }
        Set<String> settings = Stream.of(IrisBiome.class, IrisRegion.class, IrisDimension.class).flatMap(type -> Stream.of(type.getDeclaredFields()))
                .map(Field::getName).collect(Collectors.toSet());
        for (String setting : StudioPack.PLAY_SETTINGS) {
            assertTrue(setting, settings.contains(setting));
        }
        for (String setting : StudioPack.LAID_SETTINGS) {
            assertTrue(setting, settings.contains(setting));
        }
    }
}
