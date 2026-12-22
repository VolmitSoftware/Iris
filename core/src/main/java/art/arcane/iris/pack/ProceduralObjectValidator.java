package art.arcane.iris.pack;

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validate recipe keys without loading block states or allocating variant pools. */
public final class ProceduralObjectValidator {
    private ProceduralObjectValidator() {}

    static void validate(File pack, List<String> errors) {
        File folder = new File(pack, "procedural");
        Map<String, Integer> variants = new HashMap<>();
        Gson plain = new Gson();
        JsonDeserializer<IrisMaterialPalette> palette = (value, type, context) -> {
            if (!value.isJsonPrimitive()) return plain.fromJson(value, IrisMaterialPalette.class);
            String key = value.getAsString();
            if (!key.startsWith("snippet/palette/") || key.contains("..") || key.contains("\\")) {
                throw new JsonParseException("Invalid palette reference " + key);
            }
            JSONObject snippet = PackValidationIo.readJson(new File(pack, key + ".json"));
            if (snippet == null) throw new JsonParseException("Missing palette " + key);
            return plain.fromJson(snippet.toString(), IrisMaterialPalette.class);
        };
        Gson gson = new GsonBuilder().registerTypeAdapter(IrisMaterialPalette.class, palette).create();
        for (File file : PackValidationIo.listJsonRecursive(folder)) {
            String name = folder.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
            String path = name.substring(0, name.length() - 5);
            try {
                require(path.equals(ProceduralObjectCatalog.definitionPath("procedural/" + path)), "invalid recipe path");
                require(!new File(pack, "objects/procedural/" + path + ".iob").isFile(), "key already names an .iob");
                JSONObject json = PackValidationIo.parseJson(file);
                ProceduralObject recipe = gson.fromJson(json.toString(), ProceduralObject.class);
                validateRecipe(recipe);
                variants.put(path, recipe.variants());
            } catch (IOException | RuntimeException failure) {
                errors.add("procedural/" + name + " — " + failure.getMessage());
            }
        }
        for (String source : List.of("biomes", "regions", "dimensions", "snippet")) {
            for (File file : PackValidationIo.listJsonRecursive(new File(pack, source))) {
                JSONObject json = PackValidationIo.readJson(file);
                if (json != null) references(pack, file, json, variants, errors);
            }
        }
    }

    public static void validateRecipe(ProceduralObject recipe) {
        int count = recipe.variants();
        require(count >= PackLimits.MIN_PROCEDURAL_VARIANTS && count <= PackLimits.MAX_PROCEDURAL_VARIANTS,
                "variants must be between " + PackLimits.MIN_PROCEDURAL_VARIANTS + " and " + PackLimits.MAX_PROCEDURAL_VARIANTS);
        require(recipe.sink() >= PackLimits.MIN_PROCEDURAL_SINK && recipe.sink() <= PackLimits.MAX_PROCEDURAL_SINK,
                "sink must be between " + PackLimits.MIN_PROCEDURAL_SINK + " and " + PackLimits.MAX_PROCEDURAL_SINK);
        require(recipe.rootExtension() >= PackLimits.MIN_PROCEDURAL_ROOT_EXTENSION && recipe.rootExtension() <= PackLimits.MAX_PROCEDURAL_ROOT_EXTENSION,
                "rootExtension must be between " + PackLimits.MIN_PROCEDURAL_ROOT_EXTENSION + " and " + PackLimits.MAX_PROCEDURAL_ROOT_EXTENSION);
        require(!recipe.materials().isEmpty(), "materials is empty");
        Set<String> roles = new HashSet<>();
        for (var material : recipe.materials()) {
            require(material != null && !material.role().isBlank() && roles.add(material.role()), "invalid or duplicate material role");
        }
        require(recipe.rootRole() == null || roles.contains(recipe.rootRole()), "unknown rootRole");
        require(recipe.canopyRole() == null || roles.contains(recipe.canopyRole()), "unknown canopyRole");
        require(!recipe.parts().isEmpty(), "parts is empty");
        for (var part : recipe.parts()) checkPart(part, roles, 0);
        for (var decoration : recipe.decorations()) {
            require(decoration != null && roles.containsAll(decoration.on()), "invalid decoration role");
        }
    }

    private static void checkPart(ProceduralPart part, Set<String> roles, int depth) {
        require(part != null && depth <= PackLimits.MAX_PROCEDURAL_PART_DEPTH,
                "invalid part or nesting deeper than " + PackLimits.MAX_PROCEDURAL_PART_DEPTH);
        require(part.role() == null || roles.contains(part.role()), "unknown role " + part.role());
        require(part.density() >= PackLimits.MIN_PROCEDURAL_DENSITY && part.density() <= PackLimits.MAX_PROCEDURAL_DENSITY,
                "density must be between " + PackLimits.MIN_PROCEDURAL_DENSITY + " and " + PackLimits.MAX_PROCEDURAL_DENSITY);
        int shapes = (part.stem() == null ? 0 : 1) + (part.blob() == null ? 0 : 1)
                + (part.branches() == null ? 0 : 1) + (part.cluster() == null ? 0 : 1);
        require(shapes == 1, "each part needs exactly one stem, blob, branches or cluster");
        if (part.branches() != null) checkPart(part.branches().part(), roles, depth + 1);
        if (part.cluster() != null) checkPart(part.cluster().part(), roles, depth + 1);
        for (var child : part.children()) checkPart(child, roles, depth + 1);
    }

    private static void references(File pack, File file, Object value, Map<String, Integer> variants, List<String> errors) {
        if (value instanceof JSONObject json) {
            for (String field : json.keySet()) {
                Object child = json.opt(field);
                if ("place".equals(field) && child instanceof JSONArray pool) {
                    for (int i = 0; i < pool.length(); i++) {
                        String key = pool.optString(i, "");
                        if (!ProceduralObjectCatalog.isProceduralKey(key)) continue;
                        String path = ProceduralObjectCatalog.definitionPath(key);
                        Integer count = variants.get(path);
                        if (count == null && !path.isEmpty() && new File(pack, "objects/" + key + ".iob").isFile()) continue;
                        if (count == null || !ProceduralObjectCatalog.validReference(key, count)) {
                            errors.add(pack.toPath().relativize(file.toPath()) + " — invalid object " + key
                                    + (count == null ? " (unknown or malformed recipe)" : " (expected #0 through #" + (count - 1) + ")"));
                        }
                    }
                } else if (child instanceof JSONObject || child instanceof JSONArray) {
                    references(pack, file, child, variants, errors);
                }
            }
        } else if (value instanceof JSONArray array) {
            for (int i = 0; i < array.length(); i++) references(pack, file, array.opt(i), variants, errors);
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }
}
