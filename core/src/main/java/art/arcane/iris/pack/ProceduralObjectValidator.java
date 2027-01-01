package art.arcane.iris.pack;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.built.BuiltPartCheck;
import art.arcane.iris.generation.procedural.part.EmbeddedObjects;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Validate recipe keys without loading block states or allocating variant pools. */
public final class ProceduralObjectValidator {
    private ProceduralObjectValidator() {}

    static void validate(File pack, List<String> errors) {
        File folder = new File(pack, "procedural");
        Map<String, Integer> variants = new HashMap<>();
        Map<String, ProceduralObject> recipes = new TreeMap<>();
        Gson gson = new GsonBuilder().registerTypeAdapterFactory(new SnippetReferences(pack)).create();
        // Gson 2.10 can expose an unfinished recursive adapter to another worker during first use.
        gson.getAdapter(ProceduralObject.class);
        for (CheckedRecipe checked : PackValidationIo.inParallel(PackValidationIo.listJsonRecursive(folder), file -> check(pack, folder, gson, file))) {
            if (checked.recipe() == null) {
                errors.add("procedural/" + checked.path() + ".json — " + checked.problem());
            } else {
                variants.put(checked.path(), checked.recipe().variants());
                recipes.put(checked.path(), checked.recipe());
            }
        }
        recipes.forEach((path, recipe) -> embedded(pack, path, recipe, recipes, errors));
        ProceduralContentsCheck.validate(pack, errors);
        for (String source : List.of("biomes", "regions", "dimensions", "structures", "snippet", "procedural")) {
            for (File file : PackValidationIo.listJsonRecursive(new File(pack, source))) {
                Object json = PackValidationIo.readValue(file);
                if (json != null) references(pack, file, json, variants, errors);
            }
        }
    }

    private static CheckedRecipe check(File pack, File folder, Gson gson, File file) {
        String name = folder.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
        String path = name.substring(0, name.length() - 5);
        try {
            require(path.equals(ProceduralObjectCatalog.definitionPath("procedural/" + path)), "invalid path of a procedural object");
            require(!new File(pack, "objects/procedural/" + path + ".iob").isFile(), "key already names an .iob");
            JSONObject json = PackValidationIo.parseJson(file);
            ProceduralObject recipe = gson.fromJson(json.toString(), ProceduralObject.class);
            validateRecipe(recipe);
            return new CheckedRecipe(path, recipe, null);
        } catch (IOException | RuntimeException failure) {
            return new CheckedRecipe(path, null, failure.getMessage());
        }
    }

    /** The recipe is null when it has a problem. */
    private record CheckedRecipe(String path, ProceduralObject recipe, String problem) {
    }

    public static void validateRecipe(ProceduralObject recipe) {
        new RecipeCheck(recipe).run();
        BuiltPartCheck.run(recipe);
    }

    /** The objects a recipe places as parts: saved ones have to be there, and none may lead back to the recipe. */
    private static void embedded(File pack, String path, ProceduralObject recipe, Map<String, ProceduralObject> recipes, List<String> errors) {
        String problem = EmbeddedObjects.nestingProblem(path, recipe, recipes::get);
        if (problem != null) {
            errors.add("procedural/" + path + ".json — " + problem);
        }
        Set<String> saved = new TreeSet<>();
        for (ProceduralPart root : recipe.parts()) {
            for (ProceduralPart part : ProceduralPart.withAllInside(root)) {
                if (part.object() != null) {
                    for (var input : part.object().inputs()) {
                        if (input == null) continue;
                        for (String key : part.object().place()) {
                            var linked = ProceduralObjectCatalog.isProceduralKey(key) ? recipes.get(ProceduralObjectCatalog.definitionPath(key)) : null;
                            if (linked == null || linked.params().stream().noneMatch(p -> p.name().equals(input.name()))) {
                                errors.add("procedural/" + path + ".json — " + key + " has no input " + input.name());
                            }
                        }
                    }
                    part.object().place().stream().filter(key -> !ProceduralObjectCatalog.isProceduralKey(key)).forEach(saved::add);
                }
            }
        }
        for (String key : saved) {
            if (!new File(pack, "objects/" + key + ".iob").isFile()) {
                errors.add("procedural/" + path + ".json — unknown object " + key);
            }
        }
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
                            errors.add(pack.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/') + " — invalid object " + key
                                    + (count == null ? " (unknown or malformed procedural object)" : " (expected #0 through #" + (count - 1) + ")"));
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
