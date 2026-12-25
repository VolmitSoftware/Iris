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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.IrisObjectDoor;
import art.arcane.iris.structure.layout.IrisObjectDoors;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.layout.PieceDoor;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Checks that every listed door lies in the object with the name of its file, and clear of the other doors. */
final class PackDoorValidator {
    private static final Gson GSON = new Gson();

    private PackDoorValidator() {
    }

    static void validate(File packFolder, Set<String> objectKeys, List<String> errors) {
        File folder = new File(packFolder, IrisObjectDoors.FOLDER);
        List<File> files = PackValidationIo.listJsonRecursive(folder);
        files.sort(Comparator.comparing(File::getPath));
        PackDoorCatalog catalog = new PackDoorCatalog(packFolder);
        PackLayoutValidator settings = new PackLayoutValidator(packFolder, objectKeys, errors);
        for (File file : files) {
            String key = PackValidationIo.deriveKey(folder, file);
            JSONObject json = PackStructurePlacementValidator.readJsonOrReport(file, "Doors", key, errors);
            if (json == null) {
                continue;
            }
            String path = "Doors '" + key + "'";
            if (!objectKeys.contains(key)) {
                errors.add(path + " belong to missing object '" + key + "'.");
                continue;
            }
            int found = errors.size();
            settings.validate(path, json, IrisObjectDoors.class);
            PieceSize size = catalog.size(key);
            if (errors.size() == found && size != null) {
                places(path, json.getJSONArray("doors"), size, errors);
            }
        }
    }

    private static void places(String path, JSONArray doors, PieceSize size, List<String> errors) {
        LayoutBounds walls = size.footprint(0, 0, BlockFace.SOUTH);
        List<PieceDoor> placed = new ArrayList<>();
        for (int index = 0; index < doors.length(); index++) {
            String doorPath = path + ".doors[" + index + "]";
            PieceDoor door;
            try {
                door = PieceDoor.of(GSON.fromJson(doors.getJSONObject(index).toString(), IrisObjectDoor.class), size);
            } catch (JsonParseException malformed) {
                errors.add(doorPath + ".position must hold the whole numbers x, y and z.");
                return;
            }
            if (!walls.contains(door.columns()) || door.y() < 0 || door.y() + door.height() > size.height()) {
                errors.add(doorPath + " lies outside the object, which is " + size.width() + " wide, " + size.height() + " high and " + size.depth() + " deep.");
            }
            for (int other = 0; other < placed.size(); other++) {
                if (door.overlaps(placed.get(other))) {
                    errors.add(doorPath + " overlaps doors[" + other + "].");
                }
            }
            placed.add(door);
        }
    }
}
