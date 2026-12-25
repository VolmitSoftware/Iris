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

import art.arcane.iris.structure.placement.IrisStructureAnchorMode;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** Finds biomes and caves that no dimension leads to, and the structures of cave biomes that never start, so an author learns what never generates. */
final class PackReachValidator {
    private static final String SNIPPETS = "snippet";
    private static final List<String> ROOTS = List.of(PackValidator.DIMENSIONS_FOLDER, "image-maps");
    private static final List<String> FOLLOWED = List.of("regions", "biomes", "caves", SNIPPETS);
    private static final List<String> REPORTED = List.of("biomes", "caves");
    private static final String CAVE_BIOMES = "caveBiomes";

    private final Map<String, Map<String, File>> filesByFolder = new HashMap<>();
    private final Deque<File> pending = new ArrayDeque<>();
    /** The lists of cave biomes, kept until every other way to a biome is known. */
    private final List<Object> underground = new ArrayList<>();
    private boolean surfaceKnown;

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
        reach.followPending();
        reach.surfaceKnown = true;
        Map<String, File> onlyInCaves = new TreeMap<>(reach.filesByFolder.get("biomes"));
        reach.underground.forEach(reach::follow);
        reach.followPending();
        onlyInCaves.keySet().removeAll(reach.filesByFolder.get("biomes").keySet());
        List<String> warnings = new ArrayList<>();
        for (String folder : REPORTED) {
            for (String key : new TreeSet<>(reach.filesByFolder.get(folder).keySet())) {
                warnings.add(folder + "/" + key + ".json never generates, because nothing a dimension uses lists it");
            }
        }
        onlyInCaves.forEach((key, file) -> addSurfaceStructures(key, PackValidationIo.readJson(file), warnings));
        return warnings;
    }

    private static void addSurfaceStructures(String biome, JSONObject json, List<String> warnings) {
        JSONArray placements = json == null ? null : json.optJSONArray("structures");
        for (int index = 0; placements != null && index < placements.length(); index++) {
            JSONObject placement = placements.optJSONObject(index);
            if (placement != null && !IrisStructureAnchorMode.HEIGHT_BAND.name().equals(placement.optString("anchor"))) {
                warnings.add("biomes/" + biome + ".json lies only in caves, where structures[" + index + "] never starts. Set its anchor to "
                        + IrisStructureAnchorMode.HEIGHT_BAND + ".");
            }
        }
    }

    private void followPending() {
        while (!pending.isEmpty()) {
            follow(PackValidationIo.readJson(pending.removeFirst()));
        }
    }

    private void follow(Object value) {
        switch (value) {
            case JSONObject object -> object.keySet().forEach(key -> {
                if (surfaceKnown || !CAVE_BIOMES.equals(key)) {
                    follow(object.opt(key));
                } else {
                    underground.add(object.opt(key));
                }
            });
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
