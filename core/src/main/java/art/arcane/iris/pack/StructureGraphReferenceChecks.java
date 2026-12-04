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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Checks that the editable structure graph files of a pack reference pools, pieces and objects that exist. */
final class StructureGraphReferenceChecks {
    private static final String LEGACY_INDEX_KEY = "structure-index";

    private StructureGraphReferenceChecks() {
    }

    static void validateStructureStartPools(File structuresFolder,
                                            Set<String> poolKeys,
                                            List<String> blockingErrors) {
        if (!structuresFolder.isDirectory()) {
            return;
        }
        List<File> structureFiles = PackValidationIo.listJsonRecursive(structuresFolder);
        structureFiles.sort(Comparator.comparing(File::getPath));
        for (File structureFile : structureFiles) {
            String structureKey = PackValidationIo.deriveKey(structuresFolder, structureFile);
            JSONObject structure = readGraphJson(structureFile, "Structure", structureKey, blockingErrors);
            if (structure == null || isLegacyStructureIndex(structureKey, structure)) {
                continue;
            }
            String startPool = structure.optString("startPool", "").trim();
            if (startPool.isEmpty()) {
                blockingErrors.add("Structure '" + structureKey + "' does not declare a startPool.");
            } else if (!poolKeys.contains(startPool)) {
                blockingErrors.add("Structure '" + structureKey + "' references missing start pool '"
                        + startPool + "'.");
            }
        }
    }

    static void validateJigsawPools(File poolsFolder,
                                    Set<String> poolKeys,
                                    Set<String> pieceKeys,
                                    List<String> blockingErrors) {
        if (!poolsFolder.isDirectory()) {
            return;
        }
        List<File> poolFiles = PackValidationIo.listJsonRecursive(poolsFolder);
        poolFiles.sort(Comparator.comparing(File::getPath));
        for (File poolFile : poolFiles) {
            String poolKey = PackValidationIo.deriveKey(poolsFolder, poolFile);
            JSONObject pool = readGraphJson(poolFile, "Jigsaw pool", poolKey, blockingErrors);
            if (pool == null) {
                continue;
            }
            validatePoolEntries(poolKey, pool.optJSONArray("pieces"), pieceKeys, blockingErrors);
            String fallback = pool.optString("fallback", "").trim();
            if (!fallback.isEmpty() && !poolKeys.contains(fallback)) {
                blockingErrors.add("Jigsaw pool '" + poolKey + "' references missing fallback pool '"
                        + fallback + "'.");
            }
        }
    }

    static void validateJigsawPieces(File piecesFolder,
                                     Set<String> poolKeys,
                                     Set<String> objectKeys,
                                     List<String> blockingErrors) {
        if (!piecesFolder.isDirectory()) {
            return;
        }
        List<File> pieceFiles = PackValidationIo.listJsonRecursive(piecesFolder);
        pieceFiles.sort(Comparator.comparing(File::getPath));
        for (File pieceFile : pieceFiles) {
            String pieceKey = PackValidationIo.deriveKey(piecesFolder, pieceFile);
            JSONObject piece = readGraphJson(pieceFile, "Jigsaw piece", pieceKey, blockingErrors);
            if (piece == null) {
                continue;
            }
            String objectKey = piece.optString("object", "").trim();
            if (objectKey.isEmpty()) {
                blockingErrors.add("Jigsaw piece '" + pieceKey + "' does not declare an object.");
            } else if (!objectKeys.contains(objectKey)) {
                blockingErrors.add("Jigsaw piece '" + pieceKey + "' references missing object '"
                        + objectKey + "'.");
            }
            validateConnectorPools(pieceKey, piece.optJSONArray("connectors"), poolKeys, blockingErrors);
        }
    }

    static JSONObject readGraphJson(File file,
                                    String resourceType,
                                    String resourceKey,
                                    List<String> blockingErrors) {
        try {
            return new JSONObject(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            String reason = e.getMessage();
            if (reason == null || reason.isBlank()) {
                reason = e.getClass().getSimpleName();
            }
            blockingErrors.add(resourceType + " '" + resourceKey + "' has invalid JSON: " + reason);
            return null;
        }
    }

    private static void validatePoolEntries(String poolKey, JSONArray entries, Set<String> pieceKeys,
                                            List<String> blockingErrors) {
        if (entries == null) {
            return;
        }
        for (int entryIndex = 0; entryIndex < entries.length(); entryIndex++) {
            JSONObject entry = entries.optJSONObject(entryIndex);
            if (entry == null) {
                continue;
            }
            String pieceKey = entry.optString("piece", "").trim();
            if (!pieceKey.isEmpty() && !pieceKeys.contains(pieceKey)) {
                blockingErrors.add("Jigsaw pool '" + poolKey + "' pieces[" + entryIndex
                        + "] references missing piece '" + pieceKey + "'.");
            }
        }
    }

    private static void validateConnectorPools(String pieceKey, JSONArray connectors, Set<String> poolKeys,
                                               List<String> blockingErrors) {
        if (connectors == null) {
            return;
        }
        for (int connectorIndex = 0; connectorIndex < connectors.length(); connectorIndex++) {
            JSONObject connector = connectors.optJSONObject(connectorIndex);
            if (connector == null) {
                continue;
            }
            String poolKey = connector.optString("pool", "").trim();
            if (!poolKey.isEmpty() && !poolKeys.contains(poolKey)) {
                blockingErrors.add("Jigsaw piece '" + pieceKey + "' connectors[" + connectorIndex
                        + "] references missing pool '" + poolKey + "'.");
            }
        }
    }

    /** The structure index older packs carried among their structures, which is not a structure. */
    private static boolean isLegacyStructureIndex(String structureKey, JSONObject structure) {
        return LEGACY_INDEX_KEY.equals(structureKey)
                && structure.has("counts")
                && structure.has("structureSets")
                && structure.has("iris");
    }
}
