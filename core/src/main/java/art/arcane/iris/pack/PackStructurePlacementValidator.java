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

import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Set;

final class PackStructurePlacementValidator {
    private PackStructurePlacementValidator() {
    }

    static void validateStructurePlacements(File packFolder,
                                            Set<String> structureKeys,
                                            boolean validateLiveRegistries,
                                            List<String> blockingErrors) {
        StructureRegistrySnapshot registries = StructureRegistrySnapshot.capture(validateLiveRegistries, blockingErrors);
        if (registries == null) {
            return;
        }
        new StructurePlacementScan(structureKeys, registries, blockingErrors).scan(packFolder);
    }

    static void validateNativeTerrain(String path, JSONObject placement, List<String> blockingErrors) {
        StructureTerrainRules.validateNativeTerrain(path, placement, blockingErrors);
    }

    static void validateStructureStartPools(File structuresFolder, Set<String> poolKeys, List<String> blockingErrors) {
        StructureGraphReferenceChecks.validateStructureStartPools(structuresFolder, poolKeys, blockingErrors);
    }

    static void validateJigsawPools(File poolsFolder, Set<String> poolKeys, Set<String> pieceKeys,
                                    List<String> blockingErrors) {
        StructureGraphReferenceChecks.validateJigsawPools(poolsFolder, poolKeys, pieceKeys, blockingErrors);
    }

    static void validateJigsawPieces(File piecesFolder, Set<String> poolKeys, Set<String> objectKeys,
                                     List<String> blockingErrors) {
        StructureGraphReferenceChecks.validateJigsawPieces(piecesFolder, poolKeys, objectKeys, blockingErrors);
    }

    static JSONObject readGraphJson(File file, String resourceType, String resourceKey, List<String> blockingErrors) {
        return StructureGraphReferenceChecks.readGraphJson(file, resourceType, resourceKey, blockingErrors);
    }

    static String structureHostType(String folderName) {
        return switch (folderName) {
            case "dimensions" -> "Dimension";
            case "regions" -> "Region";
            case "biomes" -> "Biome";
            default -> "Resource";
        };
    }
}
