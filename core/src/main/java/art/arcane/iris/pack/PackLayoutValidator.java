/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.pack;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;
import art.arcane.iris.generation.procedural.part.ProceduralDecoration;
import art.arcane.iris.generation.procedural.part.ProceduralFixture;
import art.arcane.iris.generation.procedural.part.ProceduralSpan;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.structure.layout.AssemblyCheck;
import art.arcane.iris.structure.layout.IrisAssemblyLayout;
import art.arcane.iris.structure.layout.IrisCompoundLayout;
import art.arcane.iris.structure.layout.IrisDungeonLayout;
import art.arcane.iris.structure.layout.IrisLayoutPiece;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.layout.LayoutPlanner;
import art.arcane.iris.structure.layout.SiteGround;
import art.arcane.iris.structure.object.IrisBlockMarker;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks the layout of a structure against the annotations of the classes it is read into: one kind of layout, required
 * settings, limits, names that exist and objects the pack has.
 */
final class PackLayoutValidator {
    /** What is laid on the land of a site. Nothing is laid on ground KEEP. */
    static final List<String> LAID_ON_LAND = List.of("path", "steps", "floor", "retaining", "fence");
    private static final Gson GSON = new Gson();
    /** Where the classes lie whose fields a layout is made of. */
    private static final Set<String> CHECKED_PACKAGES = Set.of(IrisStructureLayout.class.getPackageName(), RoomFurniture.class.getPackageName());
    /** What a layout draws itself. The params of a theme are not among them: they go to the objects the layout places. */
    private static final Set<Class<?>> CHECKED_PARTS = Set.of(IrisBlockMarker.class, ProceduralDecoration.class, ProceduralFixture.class, ProceduralCondition.class, ProceduralSpan.class, ProceduralTheme.class);

    private final File packFolder;
    private final Set<String> objectKeys;
    private final List<String> errors;

    PackLayoutValidator(File packFolder, Set<String> objectKeys, List<String> errors) {
        this.packFolder = packFolder;
        this.objectKeys = objectKeys;
        this.errors = errors;
    }

    /** @param radius how far from its middle a site may reach, in blocks */
    void validate(String path, JSONObject layout, int radius) {
        int found = errors.size();
        JsonObject json = JsonParser.parseString(layout.toString()).getAsJsonObject();
        List<String> kinds = new ArrayList<>();
        List<String> set = new ArrayList<>();
        for (Field field : IrisStructureLayout.class.getDeclaredFields()) {
            if (LayoutPlanner.class.isAssignableFrom(field.getType())) {
                kinds.add(field.getName());
                if (has(json, field.getName())) {
                    set.add(field.getName());
                }
            }
        }
        if (set.size() != 1) {
            errors.add(path + " must set exactly one of " + String.join(", ", kinds)
                    + (set.isEmpty() ? "." : ", but sets " + String.join(" and ", set) + "."));
        }
        fields(path, json, IrisStructureLayout.class);
        if (errors.size() > found) {
            return;
        }
        PackDoorCatalog doors = new PackDoorCatalog(packFolder);
        if (has(json, "site") && keepsLand(json.getAsJsonObject("site"))) {
            for (String list : List.of("center", "objects")) {
                for (JsonElement piece : pieces(json.getAsJsonObject("site"), list)) {
                    GSON.fromJson(piece, IrisLayoutPiece.class).getPlace().stream().filter(key -> !doors.doors(key).isEmpty()).forEach(key ->
                            errors.add(path + ".site." + list + " places '" + key + "', which has doors, and nothing leads to them on ground KEEP."));
                }
            }
        }
        if (has(json, "assembly")) {
            JsonObject assembly = json.getAsJsonObject("assembly").deepCopy();
            for (String list : List.of("start", "pieces", "caps")) {
                assembly.add(list, pieces(assembly, list));
            }
            AssemblyCheck.problems(GSON.fromJson(assembly, IrisAssemblyLayout.class), doors, radius).forEach(problem -> errors.add(path + ".assembly." + problem));
        }
        if (has(json, "dungeon")) {
            JsonObject between = new JsonObject();
            for (String list : List.of("passages", "caps")) {
                between.add(list, pieces(json.getAsJsonObject("dungeon"), list));
            }
            AssemblyCheck.problems(GSON.fromJson(between, IrisDungeonLayout.class), doors).forEach(problem -> errors.add(path + ".dungeon." + problem));
        }
    }

    /** A list of layout pieces without mistakes in it, with what its snippets hold. */
    private JsonArray pieces(JsonObject layout, String list) {
        JsonArray pieces = new JsonArray();
        if (has(layout, list)) {
            entries(list, layout.getAsJsonArray(list), IrisLayoutPiece.class).forEach((path, entry) -> pieces.add(inlined(path, entry, IrisLayoutPiece.class)));
        }
        return pieces;
    }

    /** Checks anything else a layout reads against the class it is read into. */
    void validate(String path, JSONObject written, Class<?> type) {
        fields(path, JsonParser.parseString(written.toString()).getAsJsonObject(), type);
    }

    private void fields(String path, JsonObject json, Class<?> type) {
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) {
                continue;
            }
            String fieldPath = path + "." + field.getName();
            if (!has(json, field.getName())) {
                if (field.isAnnotationPresent(Required.class)) {
                    errors.add(fieldPath + " is required.");
                }
                continue;
            }
            JsonElement value = json.get(field.getName());
            ArrayType list = field.getAnnotation(ArrayType.class);
            if (list == null) {
                value(fieldPath, value, field.getType(), field);
            } else if (!value.isJsonArray()) {
                errors.add(fieldPath + " must be a list.");
            } else {
                Map<String, JsonElement> entries = entries(fieldPath, value.getAsJsonArray(), list.type());
                if (entries.size() < list.min()) {
                    errors.add(fieldPath + " needs at least " + list.min() + (list.min() == 1 ? " entry." : " entries."));
                }
                entries.forEach((entryPath, entry) -> value(entryPath, entry, list.type(), field));
            }
        }
    }

    /** The entries of a list by their path. A snippet that holds a list stands for all of its entries. */
    private Map<String, JsonElement> entries(String path, JsonArray written, Class<?> type) {
        Map<String, JsonElement> entries = new LinkedHashMap<>();
        for (int index = 0; index < written.size(); index++) {
            String entryPath = path + "[" + index + "]";
            JsonElement entry = written.get(index);
            JsonElement held = isSnippet(entry, type) ? held(entry, type) : null;
            if (held == null || !held.isJsonArray()) {
                entries.put(entryPath, entry);
                continue;
            }
            List<JsonElement> several = IrisData.entriesOfSnippet(held.getAsJsonArray());
            for (int inside = 0; inside < several.size(); inside++) {
                entries.put(entryPath + "[" + inside + "]", several.get(inside));
            }
        }
        return entries;
    }

    private void value(String path, JsonElement written, Class<?> type, Field field) {
        JsonElement value = inlined(path, written, type);
        if (value == null) {
            return;
        }
        if (type == ProceduralValue.class) {
            rolled(path, value, field);
        } else if (type.isEnum()) {
            named(path, value, type);
        } else if (CHECKED_PACKAGES.contains(type.getPackageName()) || CHECKED_PARTS.contains(type)) {
            if (value.isJsonObject()) {
                if (type == ProceduralCondition.class && has(value.getAsJsonObject(), "param")) {
                    errors.add(path + ".param names a param, and a layout has none.");
                }
                fields(path, value.getAsJsonObject(), type);
                if ((type == IrisSiteLayout.class || type == IrisCompoundLayout.class) && keepsLand(value.getAsJsonObject())) {
                    keptLand(path, value.getAsJsonObject(), type);
                }
                if (type == IrisSiteLayout.class && holdsNone(value.getAsJsonObject(), "objects") && holdsNone(value.getAsJsonObject(), "center")) {
                    errors.add(path + " needs objects or a center.");
                }
                if (type == IrisLayoutPiece.class && !path.contains(".assembly.") && !path.contains(".town.buildings[") && value.getAsJsonObject().get("followGround") instanceof JsonPrimitive follows && follows.getAsBoolean()) {
                    errors.add(path + ".followGround only works in an assembly and for the buildings of a town. Everything else gets level ground.");
                }
            } else {
                errors.add(path + " must be an object.");
            }
        } else if (type.isPrimitive() && type != boolean.class || Number.class.isAssignableFrom(type)) {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
                range(path, value.getAsDouble(), value.getAsDouble(), field);
            } else {
                errors.add(path + " must be a number.");
            }
        } else if (type == String.class && field.isAnnotationPresent(RegistryListResource.class)
                && List.of(field.getAnnotation(RegistryListResource.class).value()).contains(IrisObject.class)) {
            object(path, value);
        }
    }

    private static boolean keepsLand(JsonObject layout) {
        return layout.get("ground") instanceof JsonPrimitive ground && ground.getAsString().equals(SiteGround.KEEP.name());
    }

    /** Nothing is laid on land that stays as it is. */
    private void keptLand(String path, JsonObject layout, Class<?> type) {
        if (type != IrisSiteLayout.class) {
            errors.add(path + ".ground can not be KEEP. Only a site leaves the land as it is.");
            return;
        }
        for (String laid : LAID_ON_LAND) {
            if (has(layout, laid)) {
                errors.add(path + "." + laid + " has no place on ground KEEP, which leaves the land as it is.");
            }
        }
    }

    /** Whether a list of layout pieces is unset or names nothing, not even through a snippet. */
    private boolean holdsNone(JsonObject site, String list) {
        return !has(site, list) || site.get(list).isJsonArray() && entries(list, site.getAsJsonArray(list), IrisLayoutPiece.class).isEmpty();
    }

    /** The value, or what the snippet it names holds; null when that is missing. */
    private JsonElement inlined(String path, JsonElement value, Class<?> type) {
        if (!isSnippet(value, type)) {
            return value;
        }
        JsonElement held = held(value, type);
        if (held == null) {
            errors.add(path + " references missing or invalid snippet '" + value.getAsString() + "'.");
        } else if (held.isJsonArray()) {
            errors.add(path + " references snippet '" + value.getAsString() + "', which holds several entries, and only a list can take those.");
            return null;
        }
        return held;
    }

    private static boolean isSnippet(JsonElement value, Class<?> type) {
        return type.isAnnotationPresent(Snippet.class) && value.isJsonPrimitive() && value.getAsString().startsWith(SnippetFolder.PREFIX);
    }

    private JsonElement held(JsonElement reference, Class<?> type) {
        File file = new SnippetFolder(type.getAnnotation(Snippet.class).value()).find(packFolder, reference.getAsString()).file();
        Object json = file == null ? null : PackValidationIo.readValue(file);
        return json == null ? null : JsonParser.parseString(json.toString());
    }

    private void rolled(String path, JsonElement value, Field field) {
        try {
            ProceduralValue rolled = GSON.fromJson(value, ProceduralValue.class);
            if (!rolled.params().isEmpty()) {
                errors.add(path + " takes a number from the param " + String.join(", ", rolled.params()) + ", and a layout has none.");
                return;
            }
            range(path, rolled.lowest(), rolled.highest(), field);
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException malformed) {
            errors.add(path + " must be a number or a [lowest, highest] range.");
        }
    }

    private void range(String path, double lowest, double highest, Field field) {
        String problem = NumberLimits.problem(field, lowest, highest);
        if (problem != null) {
            errors.add(path + " " + problem + ".");
        }
    }

    private void named(String path, JsonElement value, Class<?> type) {
        List<String> names = new ArrayList<>();
        for (Object constant : type.getEnumConstants()) {
            names.add(((Enum<?>) constant).name());
        }
        if (!value.isJsonPrimitive() || !names.contains(value.getAsString())) {
            errors.add(path + " must be one of " + String.join(", ", names) + ".");
        }
    }

    /** Procedural objects are checked with every other reference to them. */
    private void object(String path, JsonElement value) {
        String key = value.isJsonPrimitive() ? value.getAsString() : "";
        if (!ProceduralObjectCatalog.isProceduralKey(key) && !objectKeys.contains(key)) {
            errors.add(path + " references missing object '" + key + "'.");
        }
    }

    private static boolean has(JsonObject json, String field) {
        return json.has(field) && !(json.get(field) instanceof JsonNull);
    }
}
