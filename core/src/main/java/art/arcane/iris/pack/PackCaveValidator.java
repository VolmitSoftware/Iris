package art.arcane.iris.pack;

import art.arcane.iris.generation.cave.CaveBounds;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PackCaveValidator {
    private static final Set<String> NOISE_FIELDS = Set.of("noise", "biome", "$schema");

    private PackCaveValidator() {}

    static List<String> validate(File pack) {
        List<String> errors = new ArrayList<>();
        File folder = new File(pack, "caves");
        Set<String> known = new HashSet<>();
        Set<String> profiles = new HashSet<>();
        File biomes = new File(pack, "biomes");
        Set<String> biomeKeys = new HashSet<>();
        for (File file : PackValidationIo.listJsonRecursive(biomes)) biomeKeys.add(PackValidationIo.deriveKey(biomes, file));
        for (File file : PackValidationIo.listJsonRecursive(folder)) {
            String key = PackValidationIo.deriveKey(folder, file);
            String at = "caves/" + key + ".json ";
            known.add(key);
            JSONObject cave = PackValidationIo.readJson(file);
            if (cave == null) {
                errors.add(at + "requires a JSON object");
                continue;
            }
            boolean shapes = cave.has("tunnel") || cave.has("cavern");
            JSONObject noise = cave.optJSONObject("noise");
            if (noise != null) {
                profiles.add(key);
                for (String field : cave.keySet()) {
                    if (!NOISE_FIELDS.contains(field)) {
                        errors.add(at + "move " + field + " into a separate shape file or inside noise");
                    }
                }
                if (!Boolean.TRUE.equals(noise.opt("enabled"))) errors.add(at + "requires noise.enabled set to true");
                PackCaveProfileValidator.validateFields(at + "noise.", "noise.", noise, errors);
            }
            if (cave.has("noise") ? noise == null || shapes : !shapes) {
                errors.add(at + "choose a noise profile or a tunnel, cavern or both");
            }
            JSONObject cavern = cave.optJSONObject("cavern");
            JSONObject pillars = cavern == null ? null : cavern.optJSONObject("pillars");
            for (JSONObject painted : new JSONObject[]{cave, pillars}) {
                String biome = painted == null ? "" : painted.optString("biome", "");
                if (!biome.isBlank() && !biomeKeys.contains(biome)) errors.add(at + "unknown biome " + biome);
            }
            JSONObject depth = cave.optJSONObject("depth");
            if (depth != null && depth.opt("min") instanceof Number min && depth.opt("max") instanceof Number max
                    && min.doubleValue() > max.doubleValue()) errors.add(at + "depth.min exceeds depth.max");
            var json = JsonParser.parseString(cave.toString()).getAsJsonObject();
            for (String problem : CaveBounds.valuesOutOfBounds(json)) errors.add(at + problem);
        }
        for (String type : PackValidator.STRUCTURE_HOST_FOLDERS) {
            File root = new File(pack, type);
            for (File file : PackValidationIo.listJsonRecursive(root)) {
                JSONObject host = PackValidationIo.readJson(file);
                if (host == null) continue;
                String at = type + "/" + PackValidationIo.deriveKey(root, file) + ".json ";
                if (host.has("caveMode")) {
                    try {
                        CaveHost.Mode.valueOf(host.optString("caveMode", ""));
                    } catch (IllegalArgumentException invalid) {
                        errors.add(at + "caveMode must be ADD, REPLACE or DISABLE");
                    }
                }
                if (!host.has("caves")) continue;
                var caves = host.optJSONArray("caves");
                if (caves == null) {
                    errors.add(at + "caves requires an array of cave keys");
                    continue;
                }
                boolean hasNoise = host.has("caveProfile");
                Set<String> listed = new HashSet<>();
                for (int i = 0; i < caves.length(); i++) {
                    Object value = caves.opt(i);
                    if (!(value instanceof String key) || !known.contains(key)) {
                        errors.add(at + "caves[" + i + "] unknown cave " + value);
                    } else if (profiles.contains(key) && listed.add(key)) {
                        if (hasNoise) errors.add(at + "choose only one noise profile, including caveProfile");
                        hasNoise = true;
                    }
                }
            }
        }
        return errors;
    }
}
