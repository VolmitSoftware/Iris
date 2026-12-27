/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PackNativeStructureValidator {
    private PackNativeStructureValidator() {
    }

    static List<String> validateNativeStructureReplacements(File packFolder) {
        List<String> blockingErrors = new ArrayList<>();
        if (packFolder == null || !packFolder.isDirectory()) {
            return blockingErrors;
        }
        File structuresFolder = new File(packFolder, PackValidator.STRUCTURES_FOLDER);
        Map<String, JSONObject> structures = new HashMap<>();
        for (File structureFile : PackValidationIo.listJsonRecursive(structuresFolder)) {
            JSONObject structure = PackValidationIo.readJson(structureFile);
            if (structure != null) {
                structures.put(PackValidationIo.deriveKey(structuresFolder, structureFile), structure);
            }
        }

        for (String folderName : PackValidator.STRUCTURE_HOST_FOLDERS) {
            File resourceFolder = new File(packFolder, folderName);
            if (!resourceFolder.isDirectory()) {
                continue;
            }
            List<File> resourceFiles = PackValidationIo.listJsonRecursive(resourceFolder);
            resourceFiles.sort(Comparator.comparing(File::getPath));
            String resourceType = PackStructurePlacementValidator.structureHostType(folderName);
            for (File resourceFile : resourceFiles) {
                JSONObject resource = PackValidationIo.readJson(resourceFile);
                if (resource == null) {
                    continue;
                }
                JSONArray placements = resource.optJSONArray("structures");
                if (placements == null) {
                    continue;
                }
                String resourceKey = PackValidationIo.deriveKey(resourceFolder, resourceFile);
                for (int placementIndex = 0; placementIndex < placements.length(); placementIndex++) {
                    JSONObject placement = placements.optJSONObject(placementIndex);
                    if (placement == null || !placement.has("nativeSuppression")) {
                        continue;
                    }
                    Object rawSuppression = placement.opt("nativeSuppression");
                    if (!(rawSuppression instanceof String suppression)) {
                        blockingErrors.add(resourceType + " '" + resourceKey + "' structures["
                                + placementIndex + "].nativeSuppression must be NONE or REPLACE_SOURCE.");
                        continue;
                    }
                    if ("NONE".equals(suppression)) {
                        continue;
                    }
                    if (!"REPLACE_SOURCE".equals(suppression)) {
                        blockingErrors.add(resourceType + " '" + resourceKey + "' structures["
                                + placementIndex + "].nativeSuppression has unsupported value '"
                                + suppression + "'. Use NONE or REPLACE_SOURCE.");
                        continue;
                    }
                    if (!PackValidator.DIMENSIONS_FOLDER.equals(folderName)) {
                        blockingErrors.add(resourceType + " '" + resourceKey + "' structures["
                                + placementIndex + "] requests REPLACE_SOURCE, but native replacement is only"
                                + " valid on dimension-level placements.");
                        continue;
                    }
                    JSONArray references = placement.optJSONArray("structures");
                    JSONArray nativeStructures = placement.optJSONArray("nativeStructures");
                    if (nativeStructures != null && nativeStructures.length() > 0) {
                        continue;
                    }
                    if (references == null || references.length() == 0) {
                        blockingErrors.add("Dimension '" + resourceKey + "' structures[" + placementIndex
                                + "] requests REPLACE_SOURCE without any structure backend.");
                        continue;
                    }
                    for (int referenceIndex = 0; referenceIndex < references.length(); referenceIndex++) {
                        Object rawReference = references.opt(referenceIndex);
                        if (!(rawReference instanceof String structureKey) || structureKey.isBlank()) {
                            blockingErrors.add("Dimension '" + resourceKey + "' structures[" + placementIndex
                                    + "].structures[" + referenceIndex
                                    + "] must name an Iris structure for REPLACE_SOURCE.");
                            continue;
                        }
                        JSONObject structure = structures.get(structureKey);
                        if (structure == null) {
                            blockingErrors.add("Dimension '" + resourceKey + "' structures[" + placementIndex
                                    + "] cannot REPLACE_SOURCE with missing or invalid structure '"
                                    + structureKey + "'.");
                            continue;
                        }
                        if (!standsInForOne(structure.optJSONArray("standsInFor"))) {
                            blockingErrors.add("Dimension '" + resourceKey + "' structures[" + placementIndex
                                    + "] requests REPLACE_SOURCE for structure '" + structureKey
                                    + "', but its standsInFor names no valid namespaced registry key.");
                        }
                    }
                }
            }
        }
        return blockingErrors;
    }

    private static boolean standsInForOne(JSONArray sources) {
        for (int index = 0; sources != null && index < sources.length(); index++) {
            if (PackValidator.RESOURCE_KEY_PATTERN.matcher(sources.optString(index, "")).matches()) {
                return true;
            }
        }
        return false;
    }
}
