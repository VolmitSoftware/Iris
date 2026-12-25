package art.arcane.iris.pack.datapack.export.compile.cave;

import java.nio.file.Files;
import java.nio.file.Path;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.ExportTestStyles;
import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.DimensionStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.PackCompiler;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeStage;
import art.arcane.iris.pack.datapack.export.ir.AquiferDef;
import art.arcane.iris.pack.datapack.export.ir.BiomeDef;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.CompatTestPlatform;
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

            ExportIr ir = new PackCompiler(List.of(new DimensionStage(), vanillaBiomes, new CaveStage())).compile(context, stage -> {
            });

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

            PackCompiler.create().compile(ExportTestPacks.contextBuilder(data, DataVersion.V26_3).styles(new ExportTestStyles()).build(), stages::add);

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
    public void shapesAreReportedAndSkipped() throws Exception {
        String message = "Tunnels and caverns are not exported: the cave shapes listed here are missing, noise caves stay";
        for (String mode : List.of("ADD", "REPLACE")) {
            assertEquals(List.of(new ExportDiagnostic(ExportLimit.CAVE_SHAPES, "biomes/moss", message)),
                    limits("{\"cavern\":{}}", mode));
        }
        assertEquals(List.of(), limits("{\"cavern\":{}}", "DISABLE"));
    }

    @Test
    public void theBiomeOfNoiseCavesIsReported() throws Exception {
        String message = "Cave biome 'moss' is not exported: noise caves keep the biome of the place they cut through";
        for (String mode : List.of("ADD", "DISABLE")) {
            assertEquals(List.of(new ExportDiagnostic(ExportLimit.CAVE_BIOME, "biomes/moss", message)),
                    limits("{\"noise\":{\"enabled\":true},\"biome\":\"moss\"}", mode));
        }
        assertEquals(List.of(), limits("{\"noise\":{\"enabled\":true}}", "ADD"));
        assertEquals(List.of(), limits("{\"noise\":{\"enabled\":false},\"biome\":\"moss\"}", "ADD"));
    }

    @Test
    public void aBiomeThatOnlyCavesPaintIsReported() throws Exception {
        List<ExportDiagnostic> limits = limits("{\"cavern\":{\"pillars\":{\"biome\":\"crystal\"}},\"biome\":\"moss\"}", "ADD");

        assertEquals(List.of("CAVE_SHAPES biomes/moss", "CAVE_BIOME biomes/crystal"), names(limits));
        assertEquals("The biome is not exported: only cave files paint it, so its blocks, decorators and objects are missing",
                limits.getLast().message());
        assertEquals(List.of(), limits("{\"cavern\":{},\"biome\":\"crystal\"}", "DISABLE"));
    }

    @Test
    public void noiseCavesOfASurfaceBiomeAreReported() throws Exception {
        String surface = "biomes/" + CaveTestPacks.SURFACE_BIOME;
        String file = "{\"name\":\"Surface\",\"caveProfile\":" + CaveTestPacks.json(CaveTestPacks.constantProfile(0.1)) + "}";

        List<ExportDiagnostic> limits = noiseLimits(CaveTestPacks.dimension(8), List.of("moss"), null, file);

        assertEquals(List.of(new ExportDiagnostic(ExportLimit.CAVE_NOISE, surface,
                "Its noise caves are not exported for the land it covers: only the dimension and cave biomes keep theirs")), limits);
        assertEquals("a cave biome that also is on the surface", List.of("CAVE_NOISE " + surface),
                names(noiseLimits(CaveTestPacks.dimension(8), List.of(CaveTestPacks.SURFACE_BIOME), null, file)));
        JsonObject shared = CaveTestPacks.dimension(8);
        shared.add("caveProfile", CaveTestPacks.json(CaveTestPacks.constantProfile(0.1)));
        assertEquals("the noise caves of the dimension", List.of(), noiseLimits(shared, List.of("moss"), null, file));
        assertEquals("switched off", List.of(), noiseLimits(CaveTestPacks.dimension(8), List.of("moss"), null, "{\"name\":\"Surface\"}"));
    }

    @Test
    public void noiseCavesOfARegionWithoutCaveBiomesAreReported() throws Exception {
        String file = "{\"name\":\"Surface\"}";

        assertEquals(List.of("CAVE_NOISE regions/region"),
                names(noiseLimits(CaveTestPacks.dimension(8), List.of(), CaveTestPacks.constantProfile(0.1), file)));
        assertEquals(List.of(), noiseLimits(CaveTestPacks.dimension(8), List.of("moss"), CaveTestPacks.constantProfile(0.1), file));
    }

    private List<ExportDiagnostic> noiseLimits(JsonObject dimension, List<String> caveBiomes, IrisCaveProfile region, String surface) throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder(), dimension, CaveTestPacks.region(caveBiomes, region),
                Map.of("moss", CaveTestPacks.constantProfile(0.2)));
        CompatTestPlatform.write(pack, "biomes/" + CaveTestPacks.SURFACE_BIOME + ".json", surface);
        IrisData data = IrisData.openRuntime(pack);
        try {
            PackCompileContext context = CaveTestPacks.context(data, FakeCaveStyles.planar());
            context.setHeight(SURFACE);
            new BiomeStage().apply(context);

            new CaveStage().apply(context);

            return caveLimits(context);
        } finally {
            data.close();
        }
    }

    private static List<ExportDiagnostic> caveLimits(PackCompileContext context) {
        Set<ExportLimit> limits = Set.of(ExportLimit.CAVE_SHAPES, ExportLimit.CAVE_BIOME, ExportLimit.CAVE_NOISE);
        return context.diagnostics().stream().filter(diagnostic -> limits.contains(diagnostic.limit())).toList();
    }

    private static List<String> names(List<ExportDiagnostic> limits) {
        return limits.stream().map(limit -> limit.limit() + " " + limit.resource()).toList();
    }

    private List<ExportDiagnostic> limits(String cave, String mode) throws Exception {
        File pack = CaveTestPacks.pack(temporaryFolder.newFolder(), CaveTestPacks.dimension(8), CaveTestPacks.region(List.of("moss"), null),
                Map.of("moss", CaveTestPacks.constantProfile(0.1), "crystal", CaveTestPacks.constantProfile(0.1)));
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
            return caveLimits(context);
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

            CaveSelection selection = CaveSelection.resolve(CaveInputs.of(context), context.dimension(), data, context.biomeCodes(), context.carvingBands());

            assertEquals(Set.of("biomes/moss", "biomes/lantern"),
                    selection.sources().stream().map(CaveSource::resource).collect(Collectors.toSet()));
        } finally {
            data.close();
        }
    }

    @Test
    public void shapesLeaveTheNoiseCavesAsTheyAre() throws Exception {
        List<Field> caves = new ArrayList<>();
        for (boolean shaped : List.of(false, true)) {
            JsonObject dimension = CaveTestPacks.dimension(8);
            dimension.add("caves", caveKeys(shaped, "base"));
            JsonObject region = CaveTestPacks.region(List.of(), null);
            region.add("caves", caveKeys(shaped));
            File pack = CaveTestPacks.pack(temporaryFolder.newFolder("pack" + shaped), dimension, region, Map.of());
            JsonObject surface = new JsonObject();
            surface.add("caves", caveKeys(shaped));
            Files.writeString(pack.toPath().resolve("biomes/" + CaveTestPacks.SURFACE_BIOME + ".json"), surface.toString());
            Path folder = Files.createDirectories(pack.toPath().resolve("caves"));
            JsonObject base = new JsonObject();
            base.add("noise", CaveTestPacks.json(CaveTestPacks.constantProfile(0.1)));
            Files.writeString(folder.resolve("base.json"), base.toString());
            Files.writeString(folder.resolve("halls.json"), "{\"cavern\":{}}");
            Files.writeString(folder.resolve("worms.json"), "{\"tunnel\":{}}");
            IrisData data = IrisData.openRuntime(pack);
            try {
                PackCompileContext context = CaveTestPacks.context(data, FakeCaveStyles.planar());
                context.setHeight(SURFACE);
                new BiomeStage().apply(context);

                new CaveStage().apply(context);

                caves.add(context.caves());
                assertEquals(shaped ? List.of("CAVE_SHAPES dimensions/main", "CAVE_SHAPES regions/region", "CAVE_SHAPES biomes/surface") : List.of(),
                        names(caveLimits(context)));
            } finally {
                data.close();
            }
        }
        assertNotEquals(new Field.Const(1.0e6), caves.getFirst());
        assertEquals(caves.getFirst(), caves.getLast());
    }

    private static JsonArray caveKeys(boolean shaped, String... noise) {
        JsonArray keys = new JsonArray();
        for (String key : noise) {
            keys.add(key);
        }
        if (shaped) {
            keys.add("halls");
            keys.add("worms");
        }
        return keys;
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
