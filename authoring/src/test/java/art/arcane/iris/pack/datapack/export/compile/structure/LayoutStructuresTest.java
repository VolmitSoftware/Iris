package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.TemplateCell;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.ir.BinaryResource;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.nbt.io.NBTUtil;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import art.arcane.volmlib.util.nbt.tag.IntTag;
import art.arcane.volmlib.util.nbt.tag.ListTag;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

public class LayoutStructuresTest {
    private static final String TEMPLATES = "data/iris_export/structure/layout/camp";

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform();

    @Test
    public void aSurfaceLayoutExportsSitesThatStandOnLevelledLand() throws Exception {
        File pack = pack("\"structures\":[{\"structures\":[\"camp\"],\"spacing\":20,\"separation\":5,\"salt\":7}]", 4);
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = StructureTestPacks.compiled(data);

            SortedMap<String, JsonElement> json = StructureTestPacks.json(context);
            JsonObject structure = json.get("data/iris_export/worldgen/structure/placement/dimension/0/camp.json").getAsJsonObject();
            assertEquals("beard_thin", structure.get("terrain_adaptation").getAsString());
            assertEquals("WORLD_SURFACE_WG", structure.get("project_start_to_heightmap").getAsString());
            assertEquals("iris_export:layout/anchor", structure.get("start_jigsaw_name").getAsString());
            assertEquals(List.of(StructureTestPacks.DESERT, StructureTestPacks.FOREST, StructureTestPacks.MAPPED), StructureTestPacks.biomesOf(json, structure));
            assertEquals("iris_export:layout/camp", structure.get("start_pool").getAsString());
            List<CompoundTag> templates = templates(context);
            assertEquals(5, templates.size());
            assertEquals(5, json.get("data/iris_export/worldgen/template_pool/layout/camp.json").getAsJsonObject().getAsJsonArray("elements").size());
            for (CompoundTag template : templates) {
                List<String> tables = new ArrayList<>();
                int anchors = 0;
                Set<Integer> heights = new HashSet<>();
                for (CompoundTag block : template.getListTag("blocks").asCompoundTagList()) {
                    String state = template.getListTag("palette").get(block.getInt("state")).toString();
                    ListTag<IntTag> position = block.getListTag("pos").asIntTagList();
                    if (state.contains("jigsaw")) {
                        anchors++;
                    } else if (state.contains("chest")) {
                        tables.add(block.getCompoundTag("nbt").getString("LootTable"));
                    } else if (state.contains("cobblestone")) {
                        heights.add(position.get(1).asInt());
                    }
                }
                assertEquals("one block to start from", 1, anchors);
                assertEquals("the path lies in the ground row and the tents on it", Set.of(0), heights);
                assertFalse(tables.isEmpty());
                for (String table : tables) {
                    assertTrue(table, table.startsWith("iris_export:object_loot/"));
                    assertTrue(json.containsKey("data/iris_export/loot_table/" + table.substring("iris_export:".length()) + ".json"));
                }
                assertTrue(template.getListTag("entities").size() >= 3);
            }
            String report = StructureTestPacks.diagnostics(context, ExportLimit.LAYOUT_STRUCTURE).toString();
            assertTrue(report, report.contains("5 fixed sites"));
            assertTrue(report, report.contains("levels the land"));
        } finally {
            data.close();
        }
    }

    @Test
    public void aPlacedLayoutIsNamedOnceBeforeItsSitesAreBuilt() throws Exception {
        File pack = pack("\"structures\":[{\"structures\":[\"camp\"]},{\"structures\":[\"camp\"],\"allowWater\":true,\"stilt\":{}}]", 4);
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = StructureTestPacks.context(data);
            new StructureLimitStage().apply(context);

            List<ExportDiagnostic> placements = StructureTestPacks.diagnostics(context, ExportLimit.STRUCTURE_PLACEMENT);
            assertTrue(placements.toString(), placements.toString().contains("stilt foundations"));
            assertEquals(StructureTestPacks.diagnostics(StructureTestPacks.compiled(data), ExportLimit.STRUCTURE_PLACEMENT), placements);
            assertEquals(List.of("structures/camp"), StructureTestPacks.diagnostics(context, ExportLimit.LAYOUT_STRUCTURE).stream()
                    .map(ExportDiagnostic::resource).toList());
            assertTrue(context.binaryResources().isEmpty());
        } finally {
            data.close();
        }
    }

    @Test
    public void aSiteThatMayStandInWaterIsAlsoPlacedInTheSea() throws Exception {
        File pack = pack("\"structures\":[{\"structures\":[\"camp\"],\"allowWater\":true}]", 4);
        IrisData data = IrisData.openRuntime(pack);
        try {
            SortedMap<String, JsonElement> json = StructureTestPacks.json(StructureTestPacks.compiled(data));

            JsonObject structure = json.get("data/iris_export/worldgen/structure/placement/dimension/0/camp.json").getAsJsonObject();
            assertTrue(StructureTestPacks.biomesOf(json, structure).contains(StructureTestPacks.OCEAN));
        } finally {
            data.close();
        }
    }

    @Test
    public void anUndergroundLayoutKeepsItsFloorInTheBand() throws Exception {
        File pack = pack("\"structures\":[{\"structures\":[\"camp\"],\"anchor\":\"HEIGHT_BAND\",\"minHeight\":-30,\"maxHeight\":10}]", 4);
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = StructureTestPacks.compiled(data);

            JsonObject structure = StructureTestPacks.json(context)
                    .get("data/iris_export/worldgen/structure/placement/dimension/0/camp.json").getAsJsonObject();
            assertEquals("none", structure.get("terrain_adaptation").getAsString());
            assertEquals("underground_structures", structure.get("step").getAsString());
            assertFalse(structure.has("project_start_to_heightmap"));
            JsonObject height = structure.getAsJsonObject("start_height");
            assertEquals(-29, height.getAsJsonObject("min_inclusive").get("absolute").getAsInt());
            assertEquals(11, height.getAsJsonObject("max_inclusive").get("absolute").getAsInt());
        } finally {
            data.close();
        }
    }

    @Test
    public void aDungeonIsReportedAsCutOffFromTheCaves() throws Exception {
        for (String way : List.of("STAIRS", "NONE")) {
            File pack = StructureTestPacks.pack(temporaryFolder.newFolder(way), StructureTestPacks.dimension(
                    "\"structures\":[{\"structures\":[\"crypt\"],\"anchor\":\"" + (way.equals("NONE") ? "HEIGHT_BAND" : "SURFACE") + "\",\"minHeight\":-30,\"maxHeight\":100}]"), "[]");
            CompatTestPlatform.write(pack, "structures/crypt.json", """
                    {"maxSizeChunks":6,"layout":{"decay":0,"themes":[{"materials":[
                        {"role":"wall","block":"minecraft:stone"},{"role":"door","block":"minecraft:dirt"},{"role":"frame","block":"minecraft:dirt"},
                        {"role":"path","block":"minecraft:dirt"},{"role":"light","block":"minecraft:dirt"}]}],
                     "dungeon":{"count":4,"spacing":6,"entrance":{"way":"%s"}}}}
                    """.formatted(way));
            IrisData data = IrisData.openRuntime(pack);
            try {
                String report = StructureTestPacks.diagnostics(StructureTestPacks.compiled(data), ExportLimit.LAYOUT_STRUCTURE).toString();
                assertTrue(report, report.contains("fixed sites"));
                assertTrue(report, report.contains("Caves that cut into it stay open"));
                assertEquals(report, way.equals("NONE"), report.contains("nothing leads into it"));
            } finally {
                data.close();
            }
        }
    }

    @Test
    public void anAssemblyExportsItsObjectsWithTheWaysBetweenThem() throws Exception {
        for (boolean buried : new boolean[]{true, false}) {
            File pack = StructureTestPacks.pack(temporaryFolder.newFolder("buried-" + buried), StructureTestPacks.dimension(
                    "\"structures\":[{\"structures\":[\"halls\"],\"anchor\":\"" + (buried ? "HEIGHT_BAND" : "SURFACE") + "\",\"minHeight\":-30,\"maxHeight\":100}]"), "[]");
            IrisObject hall = new IrisObject(5, 5, 7);
            for (int x = -2; x <= 2; x++) {
                for (int y = -2; y <= 2; y++) {
                    for (int z = -3; z <= 3; z++) {
                        if (Math.abs(x) == 2 || Math.abs(y) == 2 || Math.abs(z) == 3) {
                            hall.getBlocks().put(new IrisBlockVector(x, y, z), B.getState("minecraft:stone"));
                        }
                    }
                }
            }
            File object = new File(pack, "objects/hall.iob");
            object.getParentFile().mkdirs();
            hall.write(object);
            CompatTestPlatform.write(pack, "doors/hall.json", """
                    {"doors":[{"side":"SOUTH","position":{"x":2,"y":1,"z":6}},{"side":"NORTH","position":{"x":2,"y":1,"z":0}}]}""");
            CompatTestPlatform.write(pack, "structures/halls.json", """
                    {"maxSizeChunks":4,"layout":{"themes":[{"materials":[{"role":"wall","block":"minecraft:stone"}]}],
                     "assembly":{"count":[3,4],"buried":%s,"start":[{"place":["hall"]}],"pieces":[{"place":["hall"]}]}}}""".formatted(buried));
            IrisData data = IrisData.openRuntime(pack);
            try {
                PackCompileContext context = StructureTestPacks.compiled(data);
                String report = StructureTestPacks.diagnostics(context, ExportLimit.LAYOUT_STRUCTURE).toString();
                assertTrue(report, report.contains("fixed sites"));
                assertEquals(report, buried, report.contains("Caves that cut into it stay open"));
                List<CompoundTag> templates = context.binaryResources().stream().filter(resource -> resource.path().contains("structure/layout/halls"))
                        .map(LayoutStructuresTest::template).toList();
                assertFalse(templates.isEmpty());
                for (CompoundTag template : templates) {
                    long stones = 0;
                    for (CompoundTag block : template.getListTag("blocks").asCompoundTagList()) {
                        stones += template.getListTag("palette").get(block.getInt("state")).toString().contains("stone") ? 1 : 0;
                    }
                    int hollow = 5 * 5 * 7 - 3 * 3 * 5;
                    assertTrue(stones + " stones", stones >= 3 * hollow - 2 * 2 * 3 && stones <= 4 * hollow - 2 * 2 * 2);
                }
            } finally {
                data.close();
            }
        }
    }

    private static CompoundTag template(BinaryResource resource) {
        try {
            return (CompoundTag) NBTUtil.read(new ByteArrayInputStream(resource.bytes()), true).getTag();
        } catch (IOException malformed) {
            throw new UncheckedIOException(malformed);
        }
    }

    @Test
    public void aLayoutThatFitsNowhereIsReported() throws Exception {
        File pack = pack("\"structures\":[{\"structures\":[\"camp\"]}]", 4);
        CompatTestPlatform.write(pack, "structures/camp.json", """
                {"maxSizeChunks":1,"layout":{"site":{"pattern":"RING","count":4,"radius":40,"objects":[{"place":["procedural/tent"]}]}}}
                """);
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = StructureTestPacks.compiled(data);

            assertTrue(templates(context).isEmpty());
            assertFalse(StructureTestPacks.json(context).containsKey("data/iris_export/worldgen/structure_set/placement/dimension/0.json"));
            String report = StructureTestPacks.diagnostics(context, ExportLimit.LAYOUT_STRUCTURE).toString();
            assertTrue(report, report.contains("not exported"));
        } finally {
            data.close();
        }
    }

    @Test
    public void aStructureThatFailsIsLeftOutWithALineInTheReport() throws Exception {
        IrisData data = IrisData.openRuntime(pack("\"structures\":[]", 4));
        try {
            PackCompileContext context = StructureTestPacks.context(data);
            int resources = context.jsonResources().size();
            IrisStructure broken = mock(IrisStructure.class);
            doReturn("broken").when(broken).getLoadKey();
            doThrow(new IllegalStateException("no such room")).when(broken).getLayout();

            assertEquals(Optional.empty(), new LayoutStructures(context).structure(broken, false, 0, 0, false, "#iris_export:placement/dimension"));

            assertEquals(List.of("structures/broken: It is not exported, because its layout could not be built: no such room"),
                    StructureTestPacks.diagnostics(context, ExportLimit.LAYOUT_STRUCTURE).stream()
                            .map((ExportDiagnostic diagnostic) -> diagnostic.resource() + ": " + diagnostic.message()).toList());
            assertEquals(resources, context.jsonResources().size());
        } finally {
            data.close();
        }
    }

    @Test
    public void airIsClearedWhateverItsKey() {
        LayoutCanvas canvas = new LayoutCanvas(64, false, (String state) -> Optional.of(VanillaBlockState.parse(state)));
        NativeBlockState air = mock(NativeBlockState.class);
        doReturn("air").when(air).key();
        doReturn(true).when(air).isAir();
        canvas.set(0, 65, 0, B.getState("minecraft:stone"));
        canvas.set(1, 65, 0, air);

        LayoutCanvas.Site site = canvas.site("iris_export:layout/anchor");

        assertEquals(List.of(new TemplateCell(1, 1, 0)), site.volume().cleared());
    }

    private File pack(String placements, int tents) throws IOException {
        File pack = StructureTestPacks.pack(temporaryFolder.newFolder("pack"), StructureTestPacks.dimension(placements), "[]");
        CompatTestPlatform.write(pack, "structures/camp.json", """
                {"maxSizeChunks":3,"loot":["camp"],"layout":{"site":{"pattern":"RING","count":[%d,%d],"radius":[8,14],"stray":2,
                 "objects":[{"place":["procedural/tent"]}],"center":[{"place":["procedural/tent"]}],
                 "path":{"palette":[{"block":"minecraft:cobblestone"}]},"pathWidth":2}}}
                """.formatted(tents, tents + 3));
        CompatTestPlatform.write(pack, "procedural/tent.json", """
                {"variants":4,"materials":[{"role":"wall","block":"minecraft:stone"}],
                 "parts":[{"role":"wall","stem":{"length":[2,6],"radius":0.5}}],
                 "decorations":[{"at":"GROUND","block":"minecraft:chest","marker":"keeper","chance":1,"max":1,"radius":2}]}
                """);
        CompatTestPlatform.write(pack, "loot/camp.json", "{\"name\":\"Camp\",\"loot\":[{\"type\":\"DIAMOND\"}]}");
        CompatTestPlatform.write(pack, "markers/keeper.json", "{\"spawners\":[\"keeper\"]}");
        CompatTestPlatform.write(pack, "spawners/keeper.json", "{\"initialSpawns\":[{\"entity\":\"keeper\"}]}");
        CompatTestPlatform.write(pack, "entities/keeper.json", "{\"type\":\"minecraft:villager\"}");
        return pack;
    }

    private static List<CompoundTag> templates(PackCompileContext context) throws IOException {
        List<CompoundTag> templates = new ArrayList<>();
        for (BinaryResource resource : context.binaryResources()) {
            if (resource.path().startsWith(TEMPLATES)) {
                templates.add((CompoundTag) NBTUtil.read(new ByteArrayInputStream(resource.bytes()), true).getTag());
            }
        }
        return templates;
    }
}
