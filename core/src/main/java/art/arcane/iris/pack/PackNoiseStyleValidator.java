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

import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Refuses packs that name a noise style Iris does not have. Gson reads such a name as nothing, and the terrain of the
 * generator would come out flat.
 */
final class PackNoiseStyleValidator {
    private static final int LISTED_FILES = 5;
    private static final Set<String> STYLES = Arrays.stream(NoiseStyle.values()).map(NoiseStyle::name)
            .collect(Collectors.toUnmodifiableSet());

    private PackNoiseStyleValidator() {
    }

    static List<String> validate(File packFolder) {
        Map<String, Set<String>> unknown = new TreeMap<>();
        List<File> files = PackValidationIo.listJsonRecursive(packFolder);
        files.sort(Comparator.comparing(File::getPath));
        for (File file : files) {
            if (PackValidationIo.isScannableJsonPath(file.toPath())) {
                String name = packFolder.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
                collect(PackValidationIo.readValue(file), "", name, unknown);
            }
        }
        List<String> errors = new ArrayList<>();
        unknown.forEach((String style, Set<String> users) -> {
            int more = users.size() - LISTED_FILES;
            errors.add("Noise style " + style + " does not exist. Update the pack or choose another style in: "
                    + users.stream().limit(LISTED_FILES).collect(Collectors.joining(", "))
                    + (more > 0 ? " and " + more + (more == 1 ? " more file." : " more files.") : "."));
        });
        return errors;
    }

    private static void collect(Object json, String field, String file, Map<String, Set<String>> unknown) {
        if (json instanceof JSONArray list) {
            for (int i = 0; i < list.length(); i++) {
                collect(list.opt(i), field, file, unknown);
            }
        } else if (json instanceof JSONObject object) {
            String key = field.equals("styleReplacers") ? "find" : isGeneratorStyle(object, field) ? "style" : null;
            if (key != null && object.opt(key) instanceof String style
                    && !style.startsWith("snippet/") && !STYLES.contains(style)) {
                unknown.computeIfAbsent(style, (String ignored) -> new TreeSet<>()).add(file);
            }
            for (String name : object.keySet()) {
                collect(object.opt(name), name, file, unknown);
            }
        }
    }

    // Corridors of dungeons have a style of their own.
    private static boolean isGeneratorStyle(JSONObject object, String field) {
        return !field.equals("corridors") && PackTerrain3DValidator.STYLE_FIELDS.containsAll(object.keySet());
    }
}
