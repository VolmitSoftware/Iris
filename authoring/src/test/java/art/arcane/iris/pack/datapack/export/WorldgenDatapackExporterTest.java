package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.DimensionStage;
import art.arcane.iris.pack.datapack.export.compile.ImageMapStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.PackCompiler;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeCodes;
import art.arcane.iris.pack.datapack.export.compile.object.ObjectStage;
import art.arcane.iris.pack.datapack.export.emit.WorldgenJsonWriter;
import art.arcane.iris.pack.datapack.export.ir.BiomeDef;
import art.arcane.iris.pack.datapack.export.ir.ClimateLayout;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class WorldgenDatapackExporterTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform();

    private static final Consumer<String> NO_STAGES = stage -> {
    };

    private final List<DataVersion> writerTargets = new ArrayList<>();

    @Test
    public void exportReportsTheLoadKeyOfEveryBiomeId() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();

        WorldgenExportResult result = exporter().export(request(pack, root).build(), NO_STAGES);

        assertTrue(result.message(), result.isSuccess());
        assertEquals(Map.of("iris_export:forest_land", "Forest Land"), result.loadKeyByBiomeId());
    }

    @Test
    public void exportIsByteIdenticalAcrossRuns() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();
        List<String> stages = new ArrayList<>();

        WorldgenExportResult first = exporter().export(request(pack, root).build(), stages::add);
        WorldgenExportResult second = exporter().export(request(pack, temporaryFolder.newFolder("second").toPath()).build(), NO_STAGES);

        assertTrue(first.message(), first.isSuccess());
        assertTrue(second.message(), second.isSuccess());
        assertEquals("main-26.4.1.zip", first.output().getFileName().toString());
        assertArrayEquals(Files.readAllBytes(first.output()), Files.readAllBytes(second.output()));
        assertEquals(List.of(DataVersion.V26_4, DataVersion.V26_4), writerTargets);
        assertTrue(summary(first.output()), summary(first.output()).contains("target=26.4.1"));
        assertEquals(List.of("load", "dimension", "image-maps", "router", "write", "prune", "publish"), stages);
        assertEquals(List.of("main-26.4.1.zip"), entries(root));
    }

    @Test
    public void imageMapPackExportsWithDiagnostic() throws Exception {
        File pack = ExportTestPacks.withImageMaps(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();

        WorldgenExportResult result = exporter().export(request(pack, root).version("26.3").build(), NO_STAGES);

        assertTrue(result.message() + " " + result.diagnostics(), result.isSuccess());
        assertTrue(files(result.output()).contains("summary.txt"));
        assertEquals(List.of(DataVersion.V26_3), writerTargets);
        List<String> imageMapResources = new ArrayList<>();
        for (ExportDiagnostic diagnostic : result.diagnostics()) {
            if (diagnostic.limit() == ExportLimit.IMAGE_MAP) {
                imageMapResources.add(diagnostic.resource());
            }
        }
        assertEquals(List.of("dimensions/main", "biomes/mapped"), imageMapResources);
    }

    @Test
    public void missingDimensionIsRejected() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();

        WorldgenExportResult result = exporter().export(request(pack, root).dimension("absent").build(), NO_STAGES);

        assertFalse(result.isSuccess());
        assertTrue(result.message(), result.message().contains("'absent'"));
        assertTrue(entries(root).isEmpty());
    }

    @Test
    public void argumentErrorsAreRejectedBeforeThePackIsRead() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();

        WorldgenExportResult version = exporter().export(request(pack, root).version("1.21.1").build(), NO_STAGES);
        WorldgenExportResult older = exporter().export(request(pack, root).version("26.2").build(), NO_STAGES);
        WorldgenExportResult mode = exporter().export(request(pack, root).mode("flat").build(), NO_STAGES);
        WorldgenExportResult namespace = exporter().export(request(pack, root).namespace("Iris Export").build(), NO_STAGES);

        assertEquals("Unsupported datapack export version '1.21.1'. Supported: 26.3, 26.4.1", version.message());
        assertEquals("Unsupported datapack export version '26.2'. Supported: 26.3, 26.4.1", older.message());
        assertEquals("Unknown export mode 'flat'. Expected: preset, dimension, overworld", mode.message());
        assertEquals("Invalid export namespace 'Iris Export'", namespace.message());
        for (WorldgenExportResult result : List.of(version, older, mode, namespace)) {
            assertFalse(result.isSuccess());
        }
        assertTrue(entries(root).isEmpty());
    }

    @Test
    public void objectsFlagReachesTheCompileContext() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();
        List<Boolean> objects = new ArrayList<>();
        CompileStage recorder = new CompileStage() {
            @Override
            public String name() {
                return "objects";
            }

            @Override
            public void apply(PackCompileContext context) {
                objects.add(context.objects());
            }
        };
        WorldgenDatapackExporter exporter = new WorldgenDatapackExporter(
                target -> new SummaryWriter(target, writerTargets),
                new PackCompiler(List.of(new DimensionStage(), recorder)));

        WorldgenExportResult without = exporter.export(request(pack, root).objects(false).build(), NO_STAGES);
        WorldgenExportResult with = exporter.export(request(pack, root).build(), NO_STAGES);

        assertTrue(without.message(), without.isSuccess());
        assertTrue(with.message(), with.isSuccess());
        assertEquals(List.of(false, true), objects);
    }

    @Test
    public void climateRootsOverTheBudgetAreReported() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();
        CompileStage climate = new CompileStage() {
            @Override
            public String name() {
                return "biomes";
            }

            @Override
            public void apply(PackCompileContext context) {
                BiomeCodes base = context.biomeCodes();
                Field code = new Field.Noise("minecraft:temperature", 0.25, 0.0, null, null, null);
                for (int level = 0; level < 20; level++) {
                    code = new Field.Shared("climate/level/" + level, new Field.Binary(Field.BinaryOp.MAX, code, code));
                }
                context.setBiomeCodes(new BiomeCodes(code, base.caveCode(), base.class3d(), base.layout(), base.loadKeyByBiomeId()));
            }
        };
        WorldgenDatapackExporter exporter = new WorldgenDatapackExporter(WorldgenJsonWriter::forTarget,
                new PackCompiler(List.of(new DimensionStage(), climate)));

        WorldgenExportResult result = exporter.export(request(pack, root).build(), NO_STAGES);

        assertTrue(result.message() + " " + result.diagnostics(), result.isSuccess());
        List<ExportDiagnostic> cost = result.diagnostics().stream().filter(diagnostic -> diagnostic.limit() == ExportLimit.GENERATION_COST).toList();
        assertEquals(cost.toString(), 1, cost.size());
        assertEquals("noise_settings/" + ExportTestPacks.DIMENSION + "/temperature", cost.getFirst().resource());
        assertTrue(cost.getFirst().message(), cost.getFirst().message().contains("up to 3.15e+06 density function nodes"));
    }

    @Test
    public void createdExporterWritesTheTargetFileSet() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();
        WorldgenDatapackExporter exporter = WorldgenDatapackExporter.create();

        WorldgenExportResult current = exporter.export(request(pack, root).build(), NO_STAGES);

        assertTrue(current.message() + " " + current.diagnostics(), current.isSuccess());
        List<String> shared = List.of(
                "data/iris_export/dimension_type/main.json",
                "data/iris_export/worldgen/biome/forest_land.json",
                "data/iris_export/worldgen/biome/mapped.json",
                "data/iris_export/worldgen/biome/ocean.json",
                "data/iris_export/worldgen/density_function/main/aquifer/barrier.json",
                "data/iris_export/worldgen/density_function/main/aquifer/fluid_level_spread.json",
                "data/iris_export/worldgen/density_function/main/aquifer/lava.json",
                "data/iris_export/worldgen/density_function/main/final_density.json",
                "data/iris_export/worldgen/noise_settings/main.json",
                "data/minecraft/dimension/overworld.json",
                "pack.mcmeta",
                "pack.png");
        List<String> currentOnly = List.of(
                "data/iris_export/worldgen/density_function/main/chunk_surface_level.json",
                "data/iris_export/worldgen/density_function/main/spawn_elevation.json",
                "data/iris_export/worldgen/material_rule/main.json");
        List<String> currentFiles = files(current.output());
        assertTrue(currentFiles.toString(), currentFiles.containsAll(shared));
        assertTrue(currentFiles.toString(), currentFiles.containsAll(currentOnly));
    }

    @Test
    public void shapesAndPaintedCaveBiomesOnlyAddReports() throws Exception {
        WorldgenDatapackExporter exporter = WorldgenDatapackExporter.create();
        File plain = cavePack(temporaryFolder.newFolder("plain"), "\"base\"", "");
        File shaped = cavePack(temporaryFolder.newFolder("shaped"), "\"base\",\"halls\"", ",\"biome\":\"moss\"");

        WorldgenExportResult without = exporter.export(request(plain, temporaryFolder.newFolder("first").toPath()).build(), NO_STAGES);
        WorldgenExportResult with = exporter.export(request(shaped, temporaryFolder.newFolder("second").toPath()).build(), NO_STAGES);

        assertTrue(without.message() + " " + without.diagnostics(), without.isSuccess());
        assertTrue(with.message() + " " + with.diagnostics(), with.isSuccess());
        List<ExportDiagnostic> added = new ArrayList<>(with.diagnostics());
        added.removeAll(without.diagnostics());
        assertEquals(List.of("CAVE_SHAPES dimensions/main", "CAVE_BIOME dimensions/main", "CAVE_BIOME biomes/crystal"),
                added.stream().map(diagnostic -> diagnostic.limit() + " " + diagnostic.resource()).toList());
        List<String> files = files(with.output());
        assertTrue(files.toString(), files.contains("data/iris_export/worldgen/biome/moss.json"));
        assertTrue(files.toString(), files.stream().noneMatch(file -> file.contains("crystal") || file.contains("boulder")));
        assertArrayEquals(Files.readAllBytes(without.output()), Files.readAllBytes(with.output()));
    }

    @Test
    public void theLimitsOfAnExportShowBeforeItIsMade() throws Exception {
        File pack = cavePack(temporaryFolder.newFolder("pack"), "\"base\",\"halls\"", ",\"biome\":\"moss\"");
        Path root = temporaryFolder.newFolder("exports").toPath();
        WorldgenExportRequest request = request(pack, root).build();

        List<ExportDiagnostic> before = WorldgenDatapackExporter.limits(request);

        assertEquals(List.of(), entries(root));
        List<ExportDiagnostic> after = WorldgenDatapackExporter.create().export(request, NO_STAGES).diagnostics();
        assertTrue(before + " is not in " + after, after.containsAll(before));
        for (ExportLimit limit : List.of(ExportLimit.CAVE_SHAPES, ExportLimit.CAVE_BIOME)) {
            List<ExportDiagnostic> expected = after.stream().filter(diagnostic -> diagnostic.limit() == limit).toList();
            assertFalse(limit.name(), expected.isEmpty());
            assertEquals(expected, before.stream().filter(diagnostic -> diagnostic.limit() == limit).toList());
        }
    }

    @Test
    public void theLimitsOfAMissingDimensionAreAnError() throws Exception {
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        WorldgenExportRequest request = request(pack, temporaryFolder.newFolder("exports").toPath()).dimension("absent").build();

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> WorldgenDatapackExporter.limits(request));

        assertEquals("Dimension 'absent' was not found.", error.getMessage());
    }

    @Test
    public void noiseExpressionsExportTheirBaseNoise() throws Exception {
        String style = "{\"style\":\"SIMPLEX\",\"expression\":\"strata\"}";
        File pack = ExportTestPacks.withDimension(temporaryFolder.newFolder("pack"),
                "{\"regions\":[\"region\"],\"continentalStyle\":" + style + ",\"landBiomeStyle\":{\"expression\":\"strata\"},\"caveProfile\":{\"enabled\":true,\"baseDensityStyle\":" + style + "}}");
        CompatTestPlatform.write(pack, "biomes/Forest Land.json",
                "{\"name\":\"Forest Land\",\"generators\":[{\"generator\":\"hills\",\"min\":2,\"max\":30}]}");
        CompatTestPlatform.write(pack, "generators/hills.json", "{\"composite\":[{\"style\":" + style + "}]}");
        CompatTestPlatform.write(pack, "expressions/strata.json", "{\"expression\":\"0.5 + 0.5 * sin(x / 40) * cos(z / 40)\"}");

        WorldgenExportRequest request = request(pack, temporaryFolder.newFolder("exports").toPath()).build();
        WorldgenExportResult result = WorldgenDatapackExporter.create().export(request, NO_STAGES);

        assertTrue(result.message() + " " + result.diagnostics(), result.isSuccess());
        for (List<ExportDiagnostic> diagnostics : List.of(result.diagnostics(), WorldgenDatapackExporter.limits(request))) {
            List<String> messages = diagnostics.stream().filter(diagnostic -> diagnostic.limit() == ExportLimit.NOISE_STYLE)
                    .map(ExportDiagnostic::message).filter(message -> message.contains("'strata'")).distinct().sorted().toList();
            assertEquals(List.of("Noise expression 'strata' is not exported; the base noise style FLAT is used",
                    "Noise expression 'strata' is not exported; the base noise style SIMPLEX is used"), messages);
        }
    }

    @Test
    public void everyEnvironmentExports() throws Exception {
        for (String environment : List.of("NORMAL", "NETHER", "THE_END")) {
            File pack = ExportTestPacks.withDimension(temporaryFolder.newFolder(environment),
                    "{\"regions\":[\"region\"],\"environment\":\"" + environment + "\"}");

            WorldgenExportResult result = WorldgenDatapackExporter.create()
                    .export(request(pack, temporaryFolder.newFolder().toPath()).build(), NO_STAGES);

            assertTrue(environment + ": " + result.message(), result.isSuccess());
            JsonObject type = json(result.output(), "data/iris_export/dimension_type/main.json");
            assertFalse(type.toString(), type.has("fixed_time"));
            assertEquals(environment, !environment.equals("NORMAL"), type.has("has_fixed_time") && type.get("has_fixed_time").getAsBoolean());
        }
    }

    @Test
    public void onlyThePlacedObjectTemplateShips() throws Exception {
        File pack = objectPack(temporaryFolder.newFolder("pack"));
        Path root = temporaryFolder.newFolder("exports").toPath();
        List<String> written = new ArrayList<>();
        WorldgenDatapackExporter exporter = new WorldgenDatapackExporter(target -> ir -> {
            SortedMap<String, byte[]> output = WorldgenJsonWriter.forTarget(target).write(ir);
            written.addAll(output.keySet());
            return output;
        }, new PackCompiler(List.of(new DimensionStage(), new UnreachablePlainsStage(), new ObjectStage())));

        WorldgenExportResult result = exporter.export(request(pack, root).build(), NO_STAGES);

        assertTrue(result.message() + " " + result.diagnostics(), result.isSuccess());
        assertTrue(written.toString(), written.stream().anyMatch(file -> file.endsWith(".nbt") && file.contains("/rocks/pillar")));
        assertTrue(written.toString(), written.contains("data/iris_export/worldgen/biome/plains.json"));
        List<String> files = files(result.output());
        List<String> templates = files.stream().filter(file -> file.endsWith(".nbt")).toList();
        assertFalse(files.toString(), templates.isEmpty());
        assertTrue(templates.toString(), templates.stream().allMatch(file -> file.contains("/rocks/boulder")));
        assertTrue(files.toString(), files.stream().noneMatch(file -> file.contains("/rocks/pillar")));
        assertTrue(files.toString(), files.contains("data/iris_export/worldgen/biome/forest.json"));
        assertFalse(files.toString(), files.contains("data/iris_export/worldgen/biome/plains.json"));
        List<ExportDiagnostic> trimmed = result.diagnostics().stream().filter(diagnostic -> diagnostic.limit() == ExportLimit.TRIMMED_CONTENT).toList();
        assertEquals(1, trimmed.size());
        assertTrue(trimmed.getFirst().message(), trimmed.getFirst().message().contains((written.size() - files.size()) + " of " + written.size() + " files"));
    }

    private WorldgenDatapackExporter exporter() {
        return new WorldgenDatapackExporter(target -> new SummaryWriter(target, writerTargets),
                new PackCompiler(List.of(new DimensionStage(), new ImageMapStage())));
    }

    private static WorldgenExportRequest.Builder request(File pack, Path root) {
        return WorldgenExportRequest.builder()
                .pack(pack.toPath())
                .dimension(ExportTestPacks.DIMENSION)
                .exportRoot(root);
    }

    private static File objectPack(File pack) throws IOException {
        CompatTestPlatform.write(pack, "dimensions/" + ExportTestPacks.DIMENSION + ".json", "{\"regions\":[\"region\"]}");
        CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"forest\",\"plains\"]}");
        CompatTestPlatform.write(pack, "biomes/forest.json", """
                {"name":"Forest","objects":[{"place":["rocks/boulder"],"chance":0.5,"density":1}]}
                """);
        CompatTestPlatform.write(pack, "biomes/plains.json", """
                {"name":"Plains","objects":[{"place":["rocks/pillar"],"chance":0.5,"density":1}]}
                """);
        writeObject(pack, "rocks/boulder", "minecraft:stone", "minecraft:grass_block");
        writeObject(pack, "rocks/pillar", "minecraft:stone", "minecraft:stone", "minecraft:stone");
        return pack;
    }

    private static File cavePack(File pack, String caves, String noiseBiome) throws IOException {
        CompatTestPlatform.write(pack, "dimensions/" + ExportTestPacks.DIMENSION + ".json",
                "{\"regions\":[\"region\"],\"caves\":[" + caves + "]}");
        CompatTestPlatform.write(pack, "regions/region.json", "{\"landBiomes\":[\"forest\"],\"caveBiomes\":[\"moss\"]}");
        CompatTestPlatform.write(pack, "biomes/forest.json", "{\"name\":\"Forest\"}");
        CompatTestPlatform.write(pack, "biomes/moss.json", "{\"name\":\"Moss\"}");
        CompatTestPlatform.write(pack, "biomes/crystal.json", """
                {"name":"Crystal","objects":[{"place":["rocks/boulder"],"chance":1,"density":1,"carvingSupport":"CARVING_ONLY"}]}
                """);
        CompatTestPlatform.write(pack, "caves/base.json", "{\"noise\":{\"enabled\":true}" + noiseBiome + "}");
        CompatTestPlatform.write(pack, "caves/halls.json", "{\"cavern\":{},\"biome\":\"crystal\"}");
        writeObject(pack, "rocks/boulder", "minecraft:stone", "minecraft:grass_block");
        return pack;
    }

    private static void writeObject(File pack, String key, String... column) throws IOException {
        File file = new File(pack, "objects/" + key + ".iob");
        if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) {
            throw new IOException("Could not create " + file.getParentFile());
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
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

    private static List<String> entries(Path root) throws IOException {
        try (Stream<Path> children = Files.list(root)) {
            return children.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    private static List<String> files(Path zip) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile())) {
            return file.stream().map(ZipEntry::getName).sorted().toList();
        }
    }

    private static JsonObject json(Path zip, String path) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile())) {
            return JsonParser.parseString(new String(file.getInputStream(file.getEntry(path)).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static String summary(Path zip) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile())) {
            return new String(file.getInputStream(file.getEntry("summary.txt")).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private record SummaryWriter(DataVersion target, List<DataVersion> targets) implements WorldgenJsonWriter {
        @Override
        public SortedMap<String, byte[]> write(ExportIr ir) {
            assertSame(target, ir.target());
            targets.add(target);
            String summary = "namespace=" + ir.namespace() + "\n"
                    + "target=" + ir.target().getVersion() + "\n"
                    + "mode=" + ir.mode() + "\n"
                    + "dimension=" + ir.dimension() + "\n"
                    + "noises=" + ir.noises() + "\n"
                    + "router=" + ir.router() + "\n"
                    + "climate=" + ir.climate() + "\n"
                    + "biomes=" + ir.biomes() + "\n"
                    + "material=" + ir.material() + "\n"
                    + "diagnostics=" + ir.diagnostics() + "\n";
            SortedMap<String, byte[]> files = new TreeMap<>();
            files.put("pack.mcmeta", ("{\"pack\":{\"description\":\"" + ir.namespace() + "\"}}\n").getBytes(StandardCharsets.UTF_8));
            files.put("summary.txt", summary.getBytes(StandardCharsets.UTF_8));
            return files;
        }
    }

    private static final class UnreachablePlainsStage implements CompileStage {
        private static final String FOREST = WorldgenExportRequest.DEFAULT_NAMESPACE + ":forest";
        private static final String PLAINS = WorldgenExportRequest.DEFAULT_NAMESPACE + ":plains";
        private static final Field ZERO = new Field.Const(0.0);

        @Override
        public String name() {
            return "biomes";
        }

        @Override
        public void apply(PackCompileContext context) {
            DataVersion target = context.capabilities().target();
            context.setBiomes(List.of(new BiomeDef("forest", ExportIrFixtures.biome()), new BiomeDef("plains", ExportIrFixtures.biome())));
            ClimateLayout layout = new ClimateLayout(List.of(new ClimateLayout.ClimateEntry(FOREST, ClimateLayout.ClimateAxis.TEMPERATURE, -1.0, 1.0)));
            context.setBiomeCodes(new BiomeCodes(ZERO, ZERO, ZERO, layout, Map.of(FOREST, "forest", PLAINS, "plains")));
        }
    }
}
