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

import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

final class PackObjectSurfaceValidator {
    private static final List<String> ISLAND_OBJECT_LISTS = List.of("topObjectOverrides", "bottomObjectOverrides", "extraObjects", "floatingObjects");

    private PackObjectSurfaceValidator() {
    }

    static List<String> validateUnsupportedStructureTransforms(File packFolder) {
        List<String> blockingErrors = new ArrayList<>();
        if (packFolder == null || !packFolder.isDirectory()) {
            return blockingErrors;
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
                String resourceKey = PackValidationIo.deriveKey(resourceFolder, resourceFile);
                JSONObject resource = PackStructurePlacementValidator.readJsonOrReport(
                        resourceFile, resourceType, resourceKey, blockingErrors);
                if (resource == null) {
                    continue;
                }

                JSONArray placements = resource.optJSONArray("structures");
                if (placements == null) {
                    continue;
                }
                for (int placementIndex = 0; placementIndex < placements.length(); placementIndex++) {
                    JSONObject placement = placements.optJSONObject(placementIndex);
                    if (placement == null) {
                        continue;
                    }
                    for (String field : PackValidator.UNSUPPORTED_STRUCTURE_TRANSFORM_FIELDS) {
                        if (placement.has(field)) {
                            blockingErrors.add(resourceType + " '" + resourceKey + "' structures[" + placementIndex
                                    + "] declares unsupported field '" + field
                                    + "'. Structure placement transforms are not supported; remove the field.");
                        }
                    }
                }
            }
        }
        return blockingErrors;
    }

    static List<String> validateStructures(File packFolder) {
        return validateStructures(packFolder, true);
    }

    static List<String> validateStructures(File packFolder, boolean validateLiveRegistries) {
        List<String> blockingErrors = new ArrayList<>();
        if (packFolder == null || !packFolder.isDirectory()) {
            return blockingErrors;
        }

        File structuresFolder = new File(packFolder, PackValidator.STRUCTURES_FOLDER);
        Set<String> structureKeys = ContentKeyValidator.deriveRegistrantKeysExact(structuresFolder);
        Set<String> objectKeys = ContentKeyValidator.deriveObjectKeysExact(new File(packFolder, PackValidator.OBJECTS_FOLDER));
        PackStructurePlacementValidator.validateStructurePlacements(
                packFolder, structureKeys, validateLiveRegistries, blockingErrors);
        PackStructurePlacementValidator.validateLayouts(packFolder, structuresFolder, objectKeys, blockingErrors);
        PackDoorValidator.validate(packFolder, objectKeys, blockingErrors);
        return blockingErrors;
    }

    static List<String> validateObjectSurfaceSupport(File packFolder) {
        List<String> blockingErrors = new ArrayList<>();
        if (packFolder == null || !packFolder.isDirectory()) {
            return blockingErrors;
        }

        PackSelectionValidator selections = new PackSelectionValidator();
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
                String key = PackValidationIo.deriveKey(resourceFolder, resourceFile);
                String path = resourceType + " '" + key + "'";
                selections.inspect(folderName, key, resource, blockingErrors);
                if ("dimensions".equals(folderName)) {
                    PackJsonFieldChecks.validateOptionalIntegerRange(
                            path, resource, "objectSurfaceSupportBuffer", PackLimits.MIN_SURFACE_SUPPORT_BUFFER, PackLimits.MAX_SURFACE_SUPPORT_BUFFER, blockingErrors);
                    PackJsonFieldChecks.validateOptionalBoolean(
                            path, resource, "requireObjectSurfaceSupport", blockingErrors);
                }
                validateObjectPlacementSurfaceSupport(path + ".objects", resource.optJSONArray("objects"), blockingErrors);
                JSONObject recipes = resource.optJSONObject("proceduralObjects");
                if (recipes != null) {
                    validateObjectPlacementSurfaceSupport(path + ".proceduralObjects.recipes", recipes.optJSONArray("recipes"), blockingErrors);
                }
                validateIslands(path, resource.optJSONArray("floatingChildBiomes"), blockingErrors);
            }
        }
        selections.checkCycles(blockingErrors);
        return blockingErrors;
    }

    private static void validateIslands(String path, JSONArray islands, List<String> blockingErrors) {
        for (int i = 0; islands != null && i < islands.length(); i++) {
            JSONObject island = islands.optJSONObject(i);
            if (island == null) {
                continue;
            }
            for (String list : ISLAND_OBJECT_LISTS) {
                validateObjectPlacementSurfaceSupport(path + ".floatingChildBiomes[" + i + "]." + list, island.optJSONArray(list), blockingErrors);
            }
        }
    }

    private static void validateObjectPlacementSurfaceSupport(String path, JSONArray placements,
                                                              List<String> blockingErrors) {
        if (placements == null) {
            return;
        }
        for (int i = 0; i < placements.length(); i++) {
            JSONObject placement = placements.optJSONObject(i);
            if (placement == null) {
                continue;
            }
            String placementPath = path + "[" + i + "]";
            PackJsonFieldChecks.validateOptionalIntegerRange(
                    placementPath, placement, "separation", IrisObjectPlacement.MIN_SEPARATION, IrisObjectPlacement.MAX_SEPARATION, blockingErrors);
            PackJsonFieldChecks.validateOptionalIntegerRange(
                    placementPath, placement, "surfaceSupportBuffer", PackLimits.MIN_SURFACE_SUPPORT_BUFFER, PackLimits.MAX_SURFACE_SUPPORT_BUFFER, blockingErrors);
            PackJsonFieldChecks.validateOptionalIntegerRange(
                    placementPath, placement, "surfaceSupportDepth",
                    PackLimits.MIN_SURFACE_SUPPORT_DEPTH, PackLimits.MAX_SURFACE_SUPPORT_DEPTH, blockingErrors);
            PackJsonFieldChecks.validateOptionalBoolean(
                    placementPath, placement, "requireSurfaceSupport", blockingErrors);
            PackJsonFieldChecks.validateOptionalHeadroom(placementPath, placement, blockingErrors);
        }
    }
}
