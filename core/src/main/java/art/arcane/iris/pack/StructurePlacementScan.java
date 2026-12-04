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
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Walks the structure placements of every dimension, region and biome in path order. Each placement declares
 * exactly one backend: editable Iris structures or native registry structures.
 */
final class StructurePlacementScan {
    private final Set<String> structureKeys;
    private final NativeStructureSourceRules nativeSources;
    private final ImportedStructureEnvelopeRules importedEnvelopes;
    private final StructurePlacementIdentity identity;
    private final List<String> blockingErrors;

    StructurePlacementScan(Set<String> structureKeys, StructureRegistrySnapshot registries,
                           List<String> blockingErrors) {
        this.structureKeys = structureKeys;
        this.nativeSources = new NativeStructureSourceRules(registries, blockingErrors);
        this.importedEnvelopes = new ImportedStructureEnvelopeRules(registries, nativeSources);
        this.identity = new StructurePlacementIdentity(blockingErrors);
        this.blockingErrors = blockingErrors;
    }

    void scan(File packFolder) {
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
                String resourceKey = PackValidationIo.deriveKey(resourceFolder, resourceFile);
                if (PackValidator.DIMENSIONS_FOLDER.equals(folderName)) {
                    importedEnvelopes.validate(resourceKey, resource);
                }
                scanResource(resourceType + " '" + resourceKey + "'", resource);
            }
        }
    }

    private void scanResource(String resourceLabel, JSONObject resource) {
        Object rawPlacements = resource.opt("structures");
        JSONArray placements = resource.optJSONArray("structures");
        if (placements == null) {
            if (resource.has("structures") && rawPlacements != JSONObject.NULL) {
                blockingErrors.add(resourceLabel + ".structures must be an array.");
            }
            return;
        }
        for (int placementIndex = 0; placementIndex < placements.length(); placementIndex++) {
            JSONObject placement = placements.optJSONObject(placementIndex);
            String placementPath = resourceLabel + " structures[" + placementIndex + "]";
            if (placement == null) {
                blockingErrors.add(placementPath + " must be an object.");
                continue;
            }
            scanPlacement(placementPath, placement);
        }
    }

    private void scanPlacement(String placementPath, JSONObject placement) {
        StructurePlacementSettingsRules.validate(placementPath, placement, blockingErrors);
        identity.register(placementPath, placement);
        JSONArray references = optionalArray(placementPath, placement, "structures");
        JSONArray nativeStructures = optionalArray(placementPath, placement, "nativeStructures");
        boolean hasIrisStructures = references != null && references.length() > 0;
        boolean hasNativeStructures = nativeStructures != null && nativeStructures.length() > 0;
        if (hasIrisStructures == hasNativeStructures) {
            blockingErrors.add(placementPath
                    + " must declare exactly one non-empty backend: structures or nativeStructures.");
            return;
        }
        if (hasNativeStructures) {
            scanNativePlacement(placementPath, placement, nativeStructures);
            return;
        }
        StructureTerrainRules.validateEditableStructureTerrain(placementPath, placement, blockingErrors);
        scanStructureReferences(placementPath, references);
    }

    /** The array a field holds, or null after reporting a present non-null value that is not one. */
    private JSONArray optionalArray(String placementPath, JSONObject placement, String field) {
        JSONArray array = placement.optJSONArray(field);
        if (placement.has(field) && placement.opt(field) != JSONObject.NULL && array == null) {
            blockingErrors.add(placementPath + "." + field + " must be an array.");
        }
        return array;
    }

    private void scanNativePlacement(String placementPath, JSONObject placement, JSONArray nativeStructures) {
        Object anchor = placement.opt("anchor");
        if (anchor != null && anchor != JSONObject.NULL && !"LEGACY".equals(anchor)) {
            blockingErrors.add(placementPath
                    + ".anchor must be omitted, null, or LEGACY for nativeStructures.");
        }
        nativeSources.validateSources(placementPath, nativeStructures);
    }

    private void scanStructureReferences(String placementPath, JSONArray references) {
        Set<String> editableStructureKeys = new HashSet<>();
        for (int referenceIndex = 0; referenceIndex < references.length(); referenceIndex++) {
            Object rawReference = references.opt(referenceIndex);
            String referencePath = placementPath + ".structures[" + referenceIndex + "]";
            if (!(rawReference instanceof String structureKey) || structureKey.isBlank()) {
                blockingErrors.add(referencePath + " must name a non-blank Iris structure.");
                continue;
            }
            String normalizedStructureKey = structureKey.trim().toLowerCase(Locale.ROOT);
            if (!editableStructureKeys.add(normalizedStructureKey)) {
                blockingErrors.add(referencePath + " duplicates Iris structure '" + structureKey + "'.");
                continue;
            }
            if (!structureKeys.contains(structureKey)) {
                blockingErrors.add(referencePath + " references missing structure '" + structureKey + "'.");
            }
        }
    }
}
