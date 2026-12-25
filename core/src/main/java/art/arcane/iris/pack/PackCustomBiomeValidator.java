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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Finds entries of {@code customDerivitives} that share an id but not their settings. */
final class PackCustomBiomeValidator {
    private static final String BIOMES = "biomes";
    private static final String ID = "id";
    private static final String DERIVATIVE = "derivative";
    private static final String VANILLA_DERIVATIVE = "vanillaDerivative";
    private static final String NOT_SET = "not set";
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private PackCustomBiomeValidator() {
    }

    static List<String> validate(File packFolder) {
        File folder = new File(packFolder, BIOMES);
        List<File> files = new ArrayList<>(PackValidationIo.listJsonRecursive(folder));
        files.sort(File::compareTo);
        Map<String, List<Entry>> entriesById = new TreeMap<>();
        for (File file : files) {
            JSONObject biome = PackValidationIo.readJson(file);
            JSONArray customs = biome == null ? null : biome.optJSONArray("customDerivitives");
            for (int index = 0; customs != null && index < customs.length(); index++) {
                JsonObject settings = settings(customs.optJSONObject(index));
                String id = settings == null ? "" : settings.remove(ID).getAsString().trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) {
                    String name = BIOMES + "/" + PackValidationIo.deriveKey(folder, file) + ".json";
                    entriesById.computeIfAbsent(id, key -> new ArrayList<>()).add(new Entry(name, derivative(biome), settings));
                }
            }
        }
        List<String> warnings = new ArrayList<>();
        entriesById.forEach((id, entries) -> {
            List<String> differences = differences(entries);
            if (!differences.isEmpty()) {
                List<String> names = entries.stream().map(Entry::file).distinct().toList();
                warnings.add("The custom biome id '" + id + "' stands for different biomes in " + listed(names) + ": "
                        + String.join(", ", differences) + ". A server can use the settings of one file for all of them."
                        + " Give different settings different ids in customDerivitives.");
            }
        });
        return warnings;
    }

    /** With every default filled in, or null for an entry that other checks report. */
    private static JsonObject settings(JSONObject entry) {
        try {
            IrisBiomeCustom custom = entry == null ? null : GSON.fromJson(entry.toString(), IrisBiomeCustom.class);
            return custom == null || custom.getId() == null ? null : GSON.toJsonTree(custom).getAsJsonObject();
        } catch (JsonParseException | NumberFormatException invalid) {
            return null;
        }
    }

    private static String derivative(JSONObject json) {
        IrisBiome biome = new IrisBiome();
        if (json.has(DERIVATIVE)) {
            biome.setDerivative(json.optString(DERIVATIVE));
        }
        if (json.has(VANILLA_DERIVATIVE)) {
            biome.setVanillaDerivative(json.optString(VANILLA_DERIVATIVE));
        }
        String key = biome.getVanillaDerivativeKey();
        return key == null ? "" : key;
    }

    private static List<String> differences(List<Entry> entries) {
        List<String> differences = new ArrayList<>();
        addDifference(differences, DERIVATIVE, entries, Entry::derivative);
        for (String setting : entries.getFirst().settings().keySet()) {
            if (entries.stream().allMatch(entry -> isValue(entry.settings().get(setting)))) {
                addDifference(differences, setting, entries, entry -> text(entry.settings().get(setting)));
            } else if (entries.stream().map(entry -> text(entry.settings().get(setting))).distinct().count() > 1) {
                differences.add(setting);
            }
        }
        return differences;
    }

    private static void addDifference(List<String> differences, String setting, List<Entry> entries, Function<Entry, String> value) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Entry entry : entries) {
            String text = value.apply(entry);
            values.putIfAbsent(text.toLowerCase(Locale.ROOT), text.isEmpty() ? NOT_SET : text);
        }
        if (values.size() > 1) {
            differences.add(setting + " (" + String.join(", ", values.values()) + ")");
        }
    }

    private static boolean isValue(JsonElement value) {
        return value.isJsonNull() || value.isJsonPrimitive();
    }

    private static String text(JsonElement value) {
        if (value.isJsonNull() || value instanceof JsonArray array && array.isEmpty()) {
            return "";
        }
        return value.isJsonPrimitive() ? value.getAsString().trim() : value.toString();
    }

    private static String listed(List<String> names) {
        int last = names.size() - 1;
        return last == 0 ? names.getFirst() : String.join(", ", names.subList(0, last)) + " and " + names.get(last);
    }

    private record Entry(String file, String derivative, JsonObject settings) {
    }
}
