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

import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Finds biomes and caves that no dimension leads to, so an author learns that a file they wrote never generates. */
final class PackReachValidator {
    private static final String SNIPPETS = "snippet";
    private static final List<String> ROOTS = List.of(PackValidator.DIMENSIONS_FOLDER, "image-maps");
    private static final List<String> FOLLOWED = List.of("regions", "biomes", "caves", SNIPPETS);
    private static final List<String> REPORTED = List.of("biomes", "caves");

    private final Map<String, Map<String, File>> filesByFolder = new HashMap<>();
    private final Deque<File> pending = new ArrayDeque<>();

    private PackReachValidator(File pack) {
        for (String folder : FOLLOWED) {
            File root = new File(pack, folder);
            Map<String, File> files = new HashMap<>();
            for (File file : PackValidationIo.listJsonRecursive(root)) {
                files.put(PackValidationIo.deriveKey(root, file), file);
            }
            filesByFolder.put(folder, files);
        }
        for (String folder : ROOTS) {
            pending.addAll(PackValidationIo.listJsonRecursive(new File(pack, folder)));
        }
    }

    static List<String> validate(File pack) {
        PackReachValidator reach = new PackReachValidator(pack);
        while (!reach.pending.isEmpty()) {
            reach.follow(PackValidationIo.readJson(reach.pending.removeFirst()));
        }
        List<String> warnings = new ArrayList<>();
        for (String folder : REPORTED) {
            for (String key : new TreeSet<>(reach.filesByFolder.get(folder).keySet())) {
                warnings.add(folder + "/" + key + ".json never generates, because nothing a dimension uses lists it");
            }
        }
        return warnings;
    }

    private void follow(Object value) {
        switch (value) {
            case JSONObject object -> object.keySet().forEach(key -> follow(object.opt(key)));
            case JSONArray array -> array.forEach(this::follow);
            case String text -> reach(text);
            case null, default -> {
            }
        }
    }

    private void reach(String text) {
        String snippet = SNIPPETS + "/";
        filesByFolder.forEach((folder, files) -> {
            File file = files.remove(folder.equals(SNIPPETS) && text.startsWith(snippet) ? text.substring(snippet.length()) : text);
            if (file != null) {
                pending.add(file);
            }
        });
    }
}
