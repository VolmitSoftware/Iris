package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.WorldgenExportMode;
import art.arcane.iris.pack.datapack.export.WorldgenExportProgress;
import art.arcane.iris.pack.datapack.export.WorldgenExportRequest;
import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.DimensionStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.PackCompiler;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeCodes;
import art.arcane.iris.pack.datapack.export.compile.decoration.GenerationStep;
import art.arcane.iris.pack.datapack.export.ir.BinaryResource;
import art.arcane.iris.pack.datapack.export.ir.BiomeDef;
import art.arcane.iris.pack.datapack.export.ir.ClimateLayout;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.nbt.io.NBTUtil;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import art.arcane.volmlib.util.nbt.tag.Tag;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

public class ObjectStageTest {
    private static final String NAMESPACE = WorldgenExportRequest.DEFAULT_NAMESPACE;
    private static final String FOREST = NAMESPACE + ":forest";
    private static final String PLAINS = NAMESPACE + ":plains";
    private static final Field ZERO = new Field.Const(0.0);
    private static final String PLAINS_WITH_OAK = """
            {"name":"Plains","proceduralObjects":{"recipes":[{"place":["procedural/field-oak"],"chance":0.5,"density":2}]}}
            """;
    private static final String FIELD_OAK = """
            {%s"rootRole":"trunk","canopyRole":"leaves","variants":2,"seed":7,
             "materials":[{"role":"trunk","block":"minecraft:oak_log"},{"role":"leaves","block":"minecraft:oak_leaves"}],
             "parts":[{"role":"trunk","stem":{"length":[5,9],"radius":0.5},"children":[{"role":"leaves","blob":{"radius":2}}]}]}
            """;

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public BoundPlatform platform = new BoundPlatform();

    @Test
    public void objectsFalseExportsNoObjects() throws Exception {
        File pack = pack();
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, false);

            assertTrue(ir.jsonResources().isEmpty());
            assertTrue(ir.binaryResources().isEmpty());
            for (BiomeDef biome : ir.biomes()) {
                for (JsonElement step : biome.json().getAsJsonArray("features")) {
                    assertEquals(0, step.getAsJsonArray().size());
                }
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void objectsExportTemplatesFeaturesAndBiomeLists() throws Exception {
        File pack = pack();
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            assertTrue(paths(ir).stream().anyMatch(path -> path.startsWith("data/iris_export/worldgen/feature/object/")));
            assertTrue(paths(ir).stream().anyMatch(path -> path.startsWith("data/iris_export/worldgen/placed_feature/object/")));
            assertTrue(paths(ir).stream().noneMatch(path -> path.contains("configured_feature")));
            assertFalse(ir.binaryResources().isEmpty());
            for (BinaryResource template : ir.binaryResources()) {
                assertTrue(template.path(), template.path().startsWith("data/iris_export/structure/object/"));
                assertTrue(template.path().endsWith(".nbt"));
                CompoundTag root = (CompoundTag) NBTUtil.read(new ByteArrayInputStream(template.bytes()), true).getTag();
                assertEquals(5023, root.getInt("DataVersion"));
            }
            JsonArray forest = features(ir, "forest");
            assertEquals(1, forest.get(GenerationStep.VEGETAL_DECORATION.ordinal()).getAsJsonArray().size());
            assertEquals(1, forest.get(GenerationStep.SURFACE_STRUCTURES.ordinal()).getAsJsonArray().size());
            JsonArray plains = features(ir, "plains");
            assertEquals(0, plains.get(GenerationStep.VEGETAL_DECORATION.ordinal()).getAsJsonArray().size());
            assertEquals(1, plains.get(GenerationStep.SURFACE_STRUCTURES.ordinal()).getAsJsonArray().size());
            Set<String> referenced = new HashSet<>();
            for (BiomeDef biome : ir.biomes()) {
                for (JsonElement step : biome.json().getAsJsonArray("features")) {
                    for (JsonElement feature : step.getAsJsonArray()) {
                        referenced.add("data/iris_export/worldgen/placed_feature/" + feature.getAsString().substring(NAMESPACE.length() + 1) + ".json");
                    }
                }
            }
            assertTrue(paths(ir).containsAll(referenced));
            assertTrue(ir.diagnostics().stream().anyMatch(diagnostic -> diagnostic.limit() == ExportLimit.STRUCTURE_AVOIDANCE));
        } finally {
            data.close();
        }
    }

    @Test
    public void treeRecipesExportAsVegetation() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "biomes/plains.json", PLAINS_WITH_OAK);
        CompatTestPlatform.write(pack, "procedural/field-oak.json", FIELD_OAK.formatted(""));
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            JsonArray plains = features(ir, "plains");
            assertEquals(1, plains.get(GenerationStep.VEGETAL_DECORATION.ordinal()).getAsJsonArray().size());
            long templates = ir.binaryResources().stream()
                    .filter(template -> template.path().contains("/procedural/field-oak/"))
                    .count();
            assertTrue("procedural templates: " + templates, templates >= 2);
        } finally {
            data.close();
        }
    }

    @Test
    public void treeRootsReachDownToTheTerrain() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "biomes/plains.json", PLAINS_WITH_OAK);
        CompatTestPlatform.write(pack, "procedural/field-oak.json", FIELD_OAK.formatted("\"rootExtension\":3,"));
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            String placedId = features(ir, "plains").get(GenerationStep.VEGETAL_DECORATION.ordinal()).getAsJsonArray().get(0).getAsString();
            JsonObject placed = json(ir, "data/iris_export/worldgen/placed_feature/" + placedId.substring(NAMESPACE.length() + 1) + ".json");
            String featureId = placed.get("feature").getAsString();
            JsonObject feature = json(ir, "data/iris_export/worldgen/feature/" + featureId.substring(NAMESPACE.length() + 1) + ".json");
            assertEquals("minecraft:weighted_random_selector", feature.get("type").getAsString());
            Set<String> pillars = new HashSet<>();
            for (JsonElement branch : feature.getAsJsonArray("features")) {
                JsonObject entry = branch.getAsJsonObject().getAsJsonObject("data");
                JsonArray parts = entry.getAsJsonObject("feature").getAsJsonArray("features");
                for (int index = 1; index < parts.size(); index++) {
                    pillars.add(parts.get(index).getAsJsonObject().get("feature").getAsString());
                }
            }
            assertFalse(pillars.isEmpty());
            for (String pillar : pillars) {
                assertTrue(pillar, paths(ir).contains("data/iris_export/worldgen/feature/" + pillar.substring(NAMESPACE.length() + 1) + ".json"));
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void proceduralObjectsSharedByBiomesShareTemplates() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "procedural/field-oak.json", FIELD_OAK.formatted(""));
        CompatTestPlatform.write(pack, "biomes/plains.json", PLAINS_WITH_OAK);
        CompatTestPlatform.write(pack, "biomes/forest.json", PLAINS_WITH_OAK.replace("Plains", "Forest"));
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            Set<String> objects = new HashSet<>();
            for (BinaryResource template : ir.binaryResources()) {
                if (template.path().contains("field-oak")) {
                    objects.add(template.path().substring(0, template.path().lastIndexOf('/')));
                }
            }
            assertEquals(objects.toString(), 2, objects.size());
            assertEquals(1, features(ir, "forest").get(GenerationStep.VEGETAL_DECORATION.ordinal()).getAsJsonArray().size());
            assertEquals(1, features(ir, "plains").get(GenerationStep.VEGETAL_DECORATION.ordinal()).getAsJsonArray().size());
        } finally {
            data.close();
        }
    }

    @Test
    public void everyVariantOfARecipeExportsWithWhatItsBlocksHold() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["procedural/shed","huts/hut"],"chance":0.5,"rotation":{"yAxis":{"enabled":true,"interval":45}}}],
                 "proceduralObjects":{"recipes":[{"place":["procedural/shed#1"],"chance":0.5}]}}
                """);
        CompatTestPlatform.write(pack, "procedural/shed.json", """
                {"variants":3,"seed":4,"materials":[{"role":"wall","block":"minecraft:stone"}],
                 "parts":[{"role":"wall","stem":{"length":[2,6],"radius":0.5}}],
                 "decorations":[{"at":"GROUND","block":"minecraft:chest","loot":["shed","minecraft:chests/simple_dungeon"],"marker":"keeper","max":1,"radius":2.5},
                                {"at":"GROUND","block":"minecraft:spawner","spawner":"minecraft:zombie","max":1,"radius":2.5}]}
                """);
        CompatTestPlatform.write(pack, "loot/shed.json", "{\"name\":\"Shed\",\"loot\":[{\"type\":\"DIAMOND\"}]}");
        CompatTestPlatform.write(pack, "markers/keeper.json", "{\"spawners\":[\"keeper\"]}");
        CompatTestPlatform.write(pack, "spawners/keeper.json", "{\"initialSpawns\":[{\"entity\":\"keeper\",\"minSpawns\":2,\"maxSpawns\":2}]}");
        CompatTestPlatform.write(pack, "entities/keeper.json", "{\"type\":\"minecraft:villager\",\"customName\":\"&6Keeper\"}");
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            Set<String> variants = new TreeSet<>();
            for (BinaryResource template : ir.binaryResources()) {
                if (!template.path().contains("procedural/shed")) {
                    continue;
                }
                variants.add(template.path().substring(0, template.path().lastIndexOf('/')));
                CompoundTag root = (CompoundTag) NBTUtil.read(new ByteArrayInputStream(template.bytes()), true).getTag();
                List<CompoundTag> held = new ArrayList<>();
                for (Tag<?> block : root.getListTag("blocks")) {
                    if (((CompoundTag) block).containsKey("nbt")) {
                        held.add(((CompoundTag) block).getCompoundTag("nbt"));
                    }
                }
                CompoundTag chest = held.stream().filter(nbt -> nbt.containsKey("LootTable")).findFirst().orElseThrow();
                List<String> references = lootReferences(ir, chest.getString("LootTable"));
                assertEquals(List.of("iris_export:iris/shed", "minecraft:chests/simple_dungeon"), references);
                CompoundTag spawner = held.stream().filter(nbt -> nbt.containsKey("SpawnData")).findFirst().orElseThrow();
                assertEquals("minecraft:zombie", spawner.getCompoundTag("SpawnData").getCompoundTag("entity").getString("id"));
                assertEquals("one chest and one spawner: " + template.path(), 2, held.size());
                assertEquals(2, root.getListTag("entities").size());
                CompoundTag keeper = ((CompoundTag) root.getListTag("entities").get(0)).getCompoundTag("nbt");
                assertEquals("minecraft:villager", keeper.getString("id"));
                assertEquals("Keeper", keeper.getString("CustomName"));
            }
            assertEquals(variants.toString(), 3, variants.size());
            assertTrue(paths(ir).contains("data/iris_export/loot_table/iris/shed.json"));
        } finally {
            data.close();
        }
    }

    @Test
    public void aMirroredPlacementExportsBothSides() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["huts/porch"],"chance":0.5,"density":1,"mirror":"RANDOM"}]}
                """);
        writeObject(pack, "huts/porch", true, "minecraft:cobblestone", "minecraft:chest");
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            Set<Integer> chests = new TreeSet<>();
            for (BinaryResource template : ir.binaryResources()) {
                if (template.path().contains("huts/porch")) {
                    chests.add(chestX((CompoundTag) NBTUtil.read(new ByteArrayInputStream(template.bytes()), true).getTag()));
                }
            }
            assertEquals("on the east and on the west", Set.of(0, 1), chests);
        } finally {
            data.close();
        }
    }

    @Test
    public void aRecipeWithStairsExportsQuarterTurnsOnly() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["procedural/porch","procedural/rock"],"chance":0.5,
                 "rotation":{"xAxis":{"enabled":true,"min":0,"max":10,"interval":10},"yAxis":{"enabled":true,"interval":45}}}]}""");
        CompatTestPlatform.write(pack, "procedural/porch.json", """
                {"variants":1,"materials":[{"role":"wall","block":"minecraft:stone"}],
                 "parts":[{"role":"wall","blocks":[{},{"right":1,"fixture":{"block":"minecraft:oak_stairs"}}]}]}""");
        CompatTestPlatform.write(pack, "procedural/rock.json", """
                {"variants":1,"materials":[{"role":"wall","block":"minecraft:stone"}],"parts":[{"role":"wall","blocks":[{},{"right":1}]}]}""");
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            assertEquals("upright and level or on its side", 1, templates(ir, "procedural/porch").size());
            assertEquals("two tilts at two angles", 4, templates(ir, "procedural/rock").size());
            assertEquals(2, blocksOf(templates(ir, "procedural/porch").getFirst()).size());
        } finally {
            data.close();
        }
    }

    @Test
    public void hangingObjectsTouchTheRoofWithTheirBase() throws Exception {
        File pack = pack();
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["procedural/short","procedural/long"],"chance":0.5,"mode":"CEILING_HANG","carvingSupport":"CARVING_ONLY",
                 "edit":[{"chance":0.5,"find":[{"block":"minecraft:cobblestone"}],"replace":{"palette":[{"block":"minecraft:oak_stairs","data":{"half":"bottom"}}]}}]}]}""");
        String drop = """
                {"variants":1,"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"tip","block":"minecraft:cobblestone"}],
                 "parts":[{"role":"rock","stem":{"length":%d}},{"offset":{"y":%d},"role":"tip","blocks":[{}]}]}""";
        CompatTestPlatform.write(pack, "procedural/short.json", drop.formatted(2, 2));
        CompatTestPlatform.write(pack, "procedural/long.json", drop.formatted(5, 5));
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr ir = compile(data, DataVersion.V26_3, true);

            for (String name : List.of("short", "long")) {
                Map<Integer, String> column = blocksOf(templates(ir, "procedural/" + name).getFirst());
                int length = name.equals("short") ? 3 : 6;
                assertEquals(name, length, column.size());
                for (int down = 0; down < length; down++) {
                    assertEquals(name + " " + column, down == length - 1 ? "minecraft:cobblestone" : "minecraft:stone", column.get(5 - down));
                }
            }
            JsonArray modifiers = ir.jsonResources().stream().filter(resource -> resource.path().contains("placed_feature"))
                    .map(resource -> resource.json().getAsJsonObject().getAsJsonArray("placement"))
                    .filter(placement -> placement.toString().contains("environment_scan")).findFirst().orElseThrow();
            int scan = 0;
            while (!modifiers.get(scan).getAsJsonObject().get("type").getAsString().equals("minecraft:environment_scan")) {
                scan++;
            }
            assertTrue("what the processors put in is turned over too", ir.jsonResources().stream().map(resource -> resource.json().toString())
                    .anyMatch(json -> json.contains("minecraft:oak_stairs") && json.contains("\"half\":\"top\"")));
            assertEquals("the longest of them under the block of the roof", -6, modifiers.get(scan + 1).getAsJsonObject().get("y").getAsInt());
        } finally {
            data.close();
        }
    }

    private static List<CompoundTag> templates(ExportIr ir, String object) throws IOException {
        List<CompoundTag> templates = new ArrayList<>();
        for (BinaryResource template : ir.binaryResources()) {
            if (template.path().contains("/" + object + "/")) {
                templates.add((CompoundTag) NBTUtil.read(new ByteArrayInputStream(template.bytes()), true).getTag());
            }
        }
        return templates;
    }

    /** The blocks of a template by a number for their spot: the height, and 100 more for each step to the side. */
    private static Map<Integer, String> blocksOf(CompoundTag template) {
        Map<Integer, String> blocks = new TreeMap<>();
        for (CompoundTag block : template.getListTag("blocks").asCompoundTagList()) {
            List<Integer> at = new ArrayList<>();
            block.getListTag("pos").asIntTagList().forEach(coordinate -> at.add(coordinate.asInt()));
            CompoundTag state = (CompoundTag) template.getListTag("palette").get(block.getInt("state"));
            blocks.put(at.get(0) * 100 + at.get(1) + at.get(2) * 10_000, state.getString("id"));
        }
        return blocks;
    }

    private static int chestX(CompoundTag template) {
        for (CompoundTag block : template.getListTag("blocks").asCompoundTagList()) {
            if (template.getListTag("palette").get(block.getInt("state")).toString().contains("chest")) {
                return block.getListTag("pos").asIntTagList().get(0).asInt();
            }
        }
        throw new AssertionError("No chest in " + template);
    }

    @Test
    public void lootBoundPerBiome() throws Exception {
        File pack = pack();
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr modern = compile(data, DataVersion.V26_3, true);

            String forestHut = features(modern, "forest").get(GenerationStep.SURFACE_STRUCTURES.ordinal()).getAsJsonArray().get(0).getAsString();
            String plainsHut = features(modern, "plains").get(GenerationStep.SURFACE_STRUCTURES.ordinal()).getAsJsonArray().get(0).getAsString();
            assertNotEquals(forestHut, plainsHut);
            String forestTable = appendedLoot(modern, forestHut);
            String plainsTable = appendedLoot(modern, plainsHut);
            assertNotEquals(forestTable, plainsTable);
            assertTrue(lootReferences(modern, forestTable).contains("iris_export:iris/forest_loot"));
            assertTrue(lootReferences(modern, plainsTable).contains("iris_export:iris/plains_loot"));
            assertTrue(paths(modern).contains("data/iris_export/loot_table/iris/forest_loot.json"));

        } finally {
            data.close();
        }
    }

    @Test
    public void exportIsDeterministic() throws Exception {
        File pack = pack();
        IrisData data = IrisData.openRuntime(pack);
        try {
            ExportIr first = compile(data, DataVersion.V26_3, true);
            ExportIr second = compile(data, DataVersion.V26_3, true);

            assertEquals(first.jsonResources(), second.jsonResources());
            assertEquals(first.binaryResources().size(), second.binaryResources().size());
            for (int index = 0; index < first.binaryResources().size(); index++) {
                assertEquals(first.binaryResources().get(index).path(), second.binaryResources().get(index).path());
                assertArrayEquals(first.binaryResources().get(index).bytes(), second.binaryResources().get(index).bytes());
            }
            assertEquals(first.biomes(), second.biomes());
        } finally {
            data.close();
        }
    }

    private static ExportIr compile(IrisData data, DataVersion target, boolean objects) {
        IrisDimension dimension = data.getDimensionLoader().load("main", false);
        PackCompileContext context = PackCompileContext.builder()
                .data(data)
                .dimension(dimension)
                .capabilities(ExportCapabilities.forTarget(target))
                .namespace(NAMESPACE)
                .mode(WorldgenExportMode.PRESET)
                .objects(objects)
                .build();
        CompileStage biomes = new CompileStage() {
            @Override
            public String name() {
                return "biomes";
            }

            @Override
            public void apply(PackCompileContext context) {
                JsonObject body = new JsonObject();
                body.addProperty("has_precipitation", true);
                context.setBiomes(List.of(new BiomeDef("forest", body), new BiomeDef("plains", body)));
                ClimateLayout layout = new ClimateLayout(List.of(
                        new ClimateLayout.ClimateEntry(FOREST, ClimateLayout.ClimateAxis.TEMPERATURE, -1.0, 0.0),
                        new ClimateLayout.ClimateEntry(PLAINS, ClimateLayout.ClimateAxis.TEMPERATURE, 0.0, 1.0)));
                context.setBiomeCodes(new BiomeCodes(ZERO, ZERO, ZERO, layout, Map.of(FOREST, "forest", PLAINS, "plains")));
            }
        };
        return new PackCompiler(List.of(new DimensionStage(), biomes, new ObjectStage())).compile(context, WorldgenExportProgress.NONE);
    }

    private File pack() throws IOException {
        File pack = temporaryFolder.newFolder("pack");
        CompatTestPlatform.write(pack, "dimensions/main.json", "{\"regions\":[\"region\"]}");
        CompatTestPlatform.write(pack, "regions/region.json", """
                {"landBiomes":["forest","plains"],
                 "objects":[{"place":["huts/hut"],"chance":0.1,"density":1,"rotation":{"yAxis":{"enabled":true,"interval":45}}}]}
                """);
        CompatTestPlatform.write(pack, "biomes/forest.json", """
                {"name":"Forest","loot":{"tables":["forest_loot"]},
                 "objects":[{"place":["trees/oak"],"chance":0.5,"density":3,"scale":{"minimumScale":0.75,"maximumScale":1.5,"variations":3}}]}
                """);
        CompatTestPlatform.write(pack, "biomes/plains.json", "{\"name\":\"Plains\",\"loot\":{\"tables\":[\"plains_loot\"]}}");
        CompatTestPlatform.write(pack, "loot/forest_loot.json", "{\"name\":\"Forest\",\"loot\":[{\"type\":\"DIAMOND\",\"rarity\":2}]}");
        CompatTestPlatform.write(pack, "loot/plains_loot.json", "{\"name\":\"Plains\",\"loot\":[{\"type\":\"WHEAT\",\"rarity\":1}]}");
        writeObject(pack, "trees/oak", "minecraft:oak_log", "minecraft:oak_leaves", "minecraft:oak_leaves");
        writeObject(pack, "huts/hut", "minecraft:cobblestone", "minecraft:chest", "minecraft:cobblestone");
        return pack;
    }

    private static void writeObject(File pack, String key, String... column) throws IOException {
        writeObject(pack, key, false, column);
    }

    private static void writeObject(File pack, String key, boolean lying, String... column) throws IOException {
        File file = new File(pack, "objects/" + key + ".iob");
        if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) {
            throw new IOException("Could not create " + file.getParentFile());
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
            out.writeInt(lying ? column.length : 1);
            out.writeInt(lying ? 1 : column.length);
            out.writeInt(1);
            out.writeUTF("Iris V2 IOB;");
            out.writeShort(column.length);
            for (String entry : column) {
                out.writeUTF(entry);
            }
            out.writeInt(column.length);
            for (int index = 0; index < column.length; index++) {
                out.writeShort(lying ? index - column.length / 2 : 0);
                out.writeShort(lying ? 0 : index - column.length / 2);
                out.writeShort(0);
                out.writeShort(index);
            }
            out.writeInt(0);
        }
    }

    private static JsonArray features(ExportIr ir, String biome) {
        for (BiomeDef definition : ir.biomes()) {
            if (definition.id().equals(biome)) {
                return definition.json().getAsJsonArray("features");
            }
        }
        throw new AssertionError("No biome " + biome);
    }

    private static String appendedLoot(ExportIr ir, String placedFeature) {
        JsonObject placed = json(ir, "data/iris_export/worldgen/placed_feature/" + placedFeature.substring(NAMESPACE.length() + 1) + ".json");
        String featureId = placed.get("feature").getAsString();
        JsonObject feature = json(ir, "data/iris_export/worldgen/feature/" + featureId.substring(NAMESPACE.length() + 1) + ".json");
        for (JsonElement processor : feature.getAsJsonObject("processors").getAsJsonArray("processors")) {
            for (JsonElement rule : processor.getAsJsonObject().getAsJsonArray("rules")) {
                JsonObject modifier = rule.getAsJsonObject().getAsJsonObject("block_entity_modifier");
                if (modifier != null) {
                    return modifier.get("loot_table").getAsString();
                }
            }
        }
        throw new AssertionError("No append_loot rule in " + featureId);
    }

    private static List<String> lootReferences(ExportIr ir, String table) {
        JsonObject loot = json(ir, "data/iris_export/loot_table/" + table.substring(NAMESPACE.length() + 1) + ".json");
        List<String> references = new ArrayList<>();
        for (JsonElement pool : loot.getAsJsonArray("pools")) {
            for (JsonElement entry : pool.getAsJsonObject().getAsJsonArray("entries")) {
                references.add(entry.getAsJsonObject().get("value").getAsString());
            }
        }
        return references;
    }

    private static JsonObject json(ExportIr ir, String path) {
        for (JsonResource resource : ir.jsonResources()) {
            if (resource.path().equals(path)) {
                return resource.json().getAsJsonObject();
            }
        }
        throw new AssertionError("No resource " + path);
    }

    private static Set<String> paths(ExportIr ir) {
        Set<String> paths = new HashSet<>();
        for (JsonResource resource : ir.jsonResources()) {
            paths.add(resource.path());
        }
        for (BinaryResource resource : ir.binaryResources()) {
            paths.add(resource.path());
        }
        return paths;
    }

    public static final class BoundPlatform extends ExternalResource {
        private static final List<String> BLOCKS = List.of("minecraft:air", "minecraft:stone", "minecraft:water",
                "minecraft:grass_block", "minecraft:oak_log", "minecraft:oak_leaves", "minecraft:cobblestone", "minecraft:chest",
                "minecraft:dirt", "minecraft:spawner", "minecraft:oak_stairs");
        private IrisSettings previousSettings;
        private CompatTestPlatform platform;
        private Path folder;

        @Override
        protected void before() throws IOException {
            previousSettings = IrisSettings.settings;
            IrisSettings.settings = new IrisSettings();
            folder = Files.createTempDirectory("iris-object-export-platform");
            platform = CompatTestPlatform.bind(folder.toFile(), BLOCKS);
            doReturn("0.9").when(IrisPlatforms.get()).minecraftVersion();
        }

        @Override
        protected void after() {
            platform.unbind();
            IrisSettings.settings = previousSettings;
            try (Stream<Path> paths = Files.walk(folder)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            } catch (IOException exception) {
                throw new IllegalStateException("Could not remove test platform folder " + folder, exception);
            }
        }
    }
}
