package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.VanillaData;
import art.arcane.iris.pack.datapack.export.compile.DimensionStage;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeCodes;
import art.arcane.iris.pack.datapack.export.compile.biome.BiomeDefinitionCompiler;
import art.arcane.iris.pack.datapack.export.ir.ClimateLayout;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.CompatTestPlatform;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

final class StructureTestPacks {
    static final String NAMESPACE = "iris_export";
    static final String FOREST = "iris_export:forest_land";
    static final String MAPPED = "iris_export:mapped";
    static final String OCEAN = "iris_export:ocean";
    static final String DESERT = "iris_export:desert";
    static final Map<String, String> EXPORTED = Map.of(FOREST, "Forest Land", MAPPED, "mapped", OCEAN, "ocean", DESERT, "desert");
    private static final Field ZERO = new Field.Const(0.0);

    private StructureTestPacks() {
    }

    static File pack(File folder, String dimensionJson, String secondRegionStructures) throws IOException {
        File pack = ExportTestPacks.withDimension(folder, dimensionJson);
        CompatTestPlatform.write(pack, "regions/second.json",
                "{\"landBiomes\":[\"desert\"],\"seaBiomes\":[\"ocean\"],\"structures\":" + secondRegionStructures + "}");
        CompatTestPlatform.write(pack, "biomes/Forest Land.json", "{\"name\":\"Forest Land\",\"derivative\":\"minecraft:forest\"}");
        CompatTestPlatform.write(pack, "biomes/mapped.json", "{\"name\":\"Mapped\",\"derivative\":\"minecraft:plains\"}");
        CompatTestPlatform.write(pack, "biomes/desert.json", "{\"name\":\"Desert\",\"derivative\":\"minecraft:desert\"}");
        return pack;
    }

    static String dimension(String extra) {
        return "{\"regions\":[\"region\",\"second\"]" + (extra.isEmpty() ? "" : "," + extra) + "}";
    }

    static PackCompileContext context(IrisData data) {
        return context(data, VanillaData.bundled(DataVersion.V26_3));
    }

    private static PackCompileContext context(IrisData data, VanillaData vanilla) {
        PackCompileContext context = ExportTestPacks.contextBuilder(data, DataVersion.V26_3).vanilla(vanilla).build();
        new DimensionStage().apply(context);
        context.setBiomeCodes(new BiomeCodes(ZERO, ZERO, ZERO, new ClimateLayout(List.of()), EXPORTED));
        BiomeDefinitionCompiler.Definitions definitions = BiomeDefinitionCompiler.compile(context, EXPORTED);
        context.setBiomes(definitions.biomes());
        context.jsonResources().addAll(definitions.tags());
        return context;
    }

    static PackCompileContext compiled(IrisData data) {
        return compiled(data, VanillaData.bundled(DataVersion.V26_3));
    }

    static PackCompileContext compiled(IrisData data, VanillaData vanilla) {
        PackCompileContext context = context(data, vanilla);
        new StructureStage().apply(context);
        return context;
    }

    static SortedMap<String, JsonElement> json(PackCompileContext context) {
        SortedMap<String, JsonElement> resources = new TreeMap<>();
        for (JsonResource resource : context.jsonResources()) {
            if (resources.put(resource.path(), resource.json()) != null) {
                throw new AssertionError("Duplicate json resource " + resource.path());
            }
        }
        return resources;
    }

    /** The biomes in the tag a structure starts in. */
    static List<String> biomesOf(SortedMap<String, JsonElement> json, JsonObject structure) {
        String tag = structure.get("biomes").getAsString().substring(NAMESPACE.length() + 2);
        List<String> ids = new ArrayList<>();
        json.get("data/" + NAMESPACE + "/tags/worldgen/biome/" + tag + ".json").getAsJsonObject().getAsJsonArray("values")
                .forEach((JsonElement id) -> ids.add(id.getAsString()));
        return ids;
    }

    static List<ExportDiagnostic> diagnostics(PackCompileContext context, ExportLimit limit) {
        List<ExportDiagnostic> matching = new ArrayList<>();
        for (ExportDiagnostic diagnostic : context.diagnostics()) {
            if (diagnostic.limit() == limit) {
                matching.add(diagnostic);
            }
        }
        return matching;
    }

    static JsonElement parse(String json) {
        return JsonParser.parseString(json);
    }
}
