package art.arcane.iris.pack.datapack.export.compile.cave;

import java.nio.file.Files;
import java.nio.file.Path;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.ExportTestStyles;
import art.arcane.iris.pack.datapack.export.WorldgenExportProgress;
import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.DimensionStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.PackCompiler;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeStage;
import art.arcane.iris.pack.datapack.export.ir.AquiferDef;
import art.arcane.iris.pack.datapack.export.ir.BiomeDef;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class CaveStageTest {
    private static final Field SURFACE = new Field.Const(120.0);

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform();

    @Test
    public void noVanillaCarversEmitted() throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack"), CaveTestPacks.dimension(8),
                CaveTestPacks.region(List.of("cave-open"), null), Map.of("cave-open", CaveTestPacks.constantProfile(0.1)));
        IrisData data = IrisData.openRuntime(pack);
        try {
            CompileStage vanillaBiomes = new FixedStage("biomes", context -> {
                JsonObject body = JsonParser.parseString("{\"carvers\":[\"minecraft:cave\",\"minecraft:canyon\"],\"features\":[]}").getAsJsonObject();
                context.setBiomes(List.of(new BiomeDef(CaveTestPacks.SURFACE_BIOME, body), new BiomeDef("cave-open", body)));
                context.setHeight(SURFACE);
                context.setBiomeCodes(CaveTestPacks.codes(CaveTestPacks.xGradient(), List.of(new CaveTestPacks.CodeRange("cave-open", -1.0, 1.0))));
            });
            PackCompileContext context = ExportTestPacks.contextBuilder(data, DataVersion.V26_3).styles(FakeCaveStyles.volumetric()).build();

            ExportIr ir = new PackCompiler(List.of(new DimensionStage(), vanillaBiomes, new CaveStage())).compile(context, WorldgenExportProgress.NONE);

            for (BiomeDef biome : ir.biomes()) {
                assertEquals(new JsonArray(), biome.json().get("carvers"));
            }
            for (JsonResource resource : ir.jsonResources()) {
                assertFalse(resource.path(), resource.path().contains("carver"));
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void defaultPipelineRunsCavesAfterTerrain() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        IrisData data = IrisData.openRuntime(pack);
        try {
            List<String> stages = new ArrayList<>();
            WorldgenExportProgress progress = new WorldgenExportProgress() {
                @Override
                public void stage(String stage) {
                    stages.add(stage);
                }

                @Override
                public void resources(int done, int total) {
                }
            };

            PackCompiler.create().compile(ExportTestPacks.contextBuilder(data, DataVersion.V26_3).styles(new ExportTestStyles()).build(), progress);

            assertTrue(stages.toString(), stages.indexOf("terrain") >= 0);
            assertTrue(stages.toString(), stages.indexOf("terrain") < stages.indexOf("caves"));
        } finally {
            data.close();
        }
    }

    @Test
    public void biomeStageCaveCodesSelectCaveProfiles() throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack"), CaveTestPacks.dimension(8),
                CaveTestPacks.region(List.of("cave-open"), null), Map.of("cave-open", CaveTestPacks.constantProfile(0.1)));
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = CaveTestPacks.context(data, FakeCaveStyles.planar());
            context.setHeight(SURFACE);
            new BiomeStage().apply(context);

            new CaveStage().apply(context);

            assertNotEquals(new Field.Const(1.0e6), context.caves());
        } finally {
            data.close();
        }
    }

    @Test
    public void cavesThatVanillaCannotReproduceAreNamed() throws Exception {
        for (String mode : List.of("ADD", "DISABLE")) {
            assertEquals("Vanilla export cannot paint caves/upper.json with its biome. Remove biome from the export copy.",
                    refusal("{\"noise\":{\"enabled\":true},\"biome\":\"moss\"}", mode));
        }
        assertEquals("", refusal("{\"noise\":{\"enabled\":true}}", "ADD"));
        assertTrue(refusal("{\"cavern\":{}}", "ADD").startsWith("Vanilla export cannot reproduce caves/upper.json."));
        assertEquals("", refusal("{\"cavern\":{}}", "DISABLE"));
    }

    private String refusal(String cave, String mode) throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder(), CaveTestPacks.dimension(8), CaveTestPacks.region(List.of("moss"), null),
                Map.of("moss", CaveTestPacks.constantProfile(0.1)));
        Files.createDirectories(pack.toPath().resolve("caves"));
        Files.writeString(pack.toPath().resolve("caves/upper.json"), cave);
        Files.writeString(pack.toPath().resolve("biomes/moss.json"),
                "{\"derivative\":\"minecraft:lush_caves\",\"caves\":[\"upper\"],\"caveMode\":\"" + mode + "\"}");
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = CaveTestPacks.context(data, FakeCaveStyles.planar());
            context.setHeight(SURFACE);
            new BiomeStage().apply(context);
            new CaveStage().apply(context);
            return "";
        } catch (IllegalArgumentException refused) {
            return refused.getMessage();
        } finally {
            data.close();
        }
    }

    @Test
    public void aCaveBiomesChildCarvesWithItsOwnProfile() throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack"), CaveTestPacks.dimension(8), CaveTestPacks.region(List.of("moss"), null),
                Map.of("moss", CaveTestPacks.constantProfile(0.1), "lantern", CaveTestPacks.constantProfile(0.4)));
        Path moss = pack.toPath().resolve("biomes/moss.json");
        JsonObject parent = JsonParser.parseString(Files.readString(moss)).getAsJsonObject();
        JsonArray children = new JsonArray();
        children.add("lantern");
        parent.add("children", children);
        Files.writeString(moss, parent.toString());
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = CaveTestPacks.context(data, FakeCaveStyles.planar());
            context.setHeight(SURFACE);
            new BiomeStage().apply(context);

            CaveSelection selection = CaveSelection.resolve(CaveInputs.of(context), context.dimension(), data, context.biomeCodes());

            assertEquals(Set.of("biomes/moss", "biomes/lantern"),
                    selection.profiles().stream().map(CaveSource::resource).collect(Collectors.toSet()));
        } finally {
            data.close();
        }
    }

    @Test
    public void namedNoiseCompilesAndUnsupportedShapesIdentifyTheirFile() throws Exception {
        for (boolean shaped : List.of(false, true)) {
            JsonObject dimension = CaveTestPacks.dimension(8);
            JsonArray keys = new JsonArray();
            keys.add("base");
            if (shaped) keys.add("halls");
            dimension.add("caves", keys);
            File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack" + shaped), dimension,
                    CaveTestPacks.region(List.of(), null), Map.of());
            var folder = Files.createDirectories(pack.toPath().resolve("caves"));
            JsonObject base = new JsonObject();
            base.add("noise", CaveTestPacks.json(CaveTestPacks.constantProfile(0.1)));
            Files.writeString(folder.resolve("base.json"), base.toString());
            Files.writeString(folder.resolve("halls.json"), "{\"cavern\":{}}");
            IrisData data = IrisData.openRuntime(pack);
            try {
                var context = CaveTestPacks.context(data, FakeCaveStyles.planar());
                context.setHeight(SURFACE);
                new BiomeStage().apply(context);
                if (shaped) {
                    var error = org.junit.Assert.assertThrows(IllegalArgumentException.class, () -> new CaveStage().apply(context));
                    assertTrue(error.getMessage(), error.getMessage().contains("caves/halls.json"));
                } else {
                    new CaveStage().apply(context);
                    assertNotEquals(new Field.Const(1.0e6), context.caves());
                }
            } finally {
                data.close();
            }
        }
    }

    @Test
    public void disabledCarvingKeepsDefaultSlots() throws Exception {
        JsonObject dimension = CaveTestPacks.dimension(20);
        dimension.addProperty("carvingEnabled", false);
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack"), dimension,
                CaveTestPacks.region(List.of("cave-open"), null), Map.of("cave-open", CaveTestPacks.constantProfile(5.0).setAllowLava(true)));
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = CaveTestPacks.context(data, FakeCaveStyles.volumetric());
            context.setHeight(SURFACE);
            context.setBiomeCodes(CaveTestPacks.codes(CaveTestPacks.xGradient(), List.of(new CaveTestPacks.CodeRange("cave-open", -1.0, 1.0))));

            new CaveStage().apply(context);

            assertEquals(new Field.Const(1.0e6), context.caves());
            AquiferDef aquifer = context.aquifer();
            AquiferDef vanilla = AquiferDef.dry(SURFACE);
            assertEquals(vanilla.barrier(), aquifer.barrier());
            assertEquals(vanilla.spread(), aquifer.spread());
            assertEquals(vanilla.lava(), aquifer.lava());
            assertEquals(vanilla.exclusion(), aquifer.exclusion());
            assertEquals(vanilla.surfaceLevel(), aquifer.surfaceLevel());
            assertEquals(-1.0, CaveTestPacks.sample(aquifer.floodedness(), context.noises(), 4, 40, 4), 0.0);
            assertTrue(context.diagnostics().isEmpty());
        } finally {
            data.close();
        }
    }

    private record FixedStage(String name, Consumer<PackCompileContext> action) implements CompileStage {
        @Override
        public void apply(PackCompileContext context) {
            action.accept(context);
        }
    }
}
