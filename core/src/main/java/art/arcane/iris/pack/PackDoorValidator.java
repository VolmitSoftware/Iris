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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.IrisObjectDoor;
import art.arcane.iris.structure.layout.IrisObjectDoors;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.layout.PieceDoor;
import art.arcane.iris.structure.object.IrisBlockMarker;
import art.arcane.iris.structure.object.IrisObjectIO;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Checks that every listed door and marker lies in the object with the name of its file, and clear of the others. */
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
            if (errors.size() != found || size == null) {
                continue;
            }
            if (json.has("doors")) {
                places(path, json.getJSONArray("doors"), size, errors);
            }
            if (json.has("markers")) {
                marks(path, packFolder, key, json.getJSONArray("markers"), size, errors);
            }
        }
    }

    private static void places(String path, JSONArray doors, PieceSize size, List<String> errors) {
        List<PieceDoor> placed = new ArrayList<>();
        for (int index = 0; index < doors.length(); index++) {
            String doorPath = path + ".doors[" + index + "]";
            IrisObjectDoor written;
            PieceDoor door;
            try {
                written = GSON.fromJson(doors.getJSONObject(index).toString(), IrisObjectDoor.class);
                door = PieceDoor.of(written, size);
            } catch (JsonParseException malformed) {
                errors.add(doorPath + ".position must hold the whole numbers x, y and z.");
                return;
            }
            leads(doorPath, written, errors);
            if (!door.isInside(size)) {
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

    private static void marks(String path, File packFolder, String key, JSONArray markers, PieceSize size, List<String> errors) {
        List<IrisBlockMarker> read = new ArrayList<>();
        Set<IrisBlockVector> centers = new HashSet<>();
        try {
            for (int index = 0; index < markers.length(); index++) {
                IrisBlockMarker marker = GSON.fromJson(markers.getJSONObject(index).toString(), IrisBlockMarker.class);
                read.add(marker);
                centers.add(IrisObjectDoors.center(marker.getPosition(), size.width(), size.height(), size.depth()));
            }
        } catch (JsonParseException malformed) {
            // Named below, after the mistakes of the markers before it.
        }
        Set<IrisBlockVector> filled;
        try {
            filled = IrisObjectIO.readFilled(new File(packFolder, PackValidator.OBJECTS_FOLDER + "/" + key + ".iob"), centers);
        } catch (IOException unreadable) {
            // The check of the object itself reports it.
            return;
        }
        Map<IrisPosition, Integer> marked = new HashMap<>();
        for (int index = 0; index < read.size(); index++) {
            String markerPath = path + ".markers[" + index + "]";
            IrisBlockMarker written = read.get(index);
            if (!new File(packFolder, "markers/" + written.getMarker() + ".json").isFile()) {
                errors.add(markerPath + " sets missing marker '" + written.getMarker() + "'.");
            }
            IrisPosition at = written.getPosition();
            if (at.getX() < 0 || at.getY() < 0 || at.getZ() < 0 || at.getX() >= size.width() || at.getY() >= size.height() || at.getZ() >= size.depth()) {
                errors.add(markerPath + " lies outside the object, which is " + size.width() + " wide, " + size.height() + " high and " + size.depth() + " deep.");
            } else if (!filled.contains(IrisObjectDoors.center(at, size.width(), size.height(), size.depth()))) {
                errors.add(markerPath + " is on no block of the object.");
            }
            Integer first = marked.putIfAbsent(at, index);
            if (first != null) {
                errors.add(markerPath + " is on the same block as markers[" + first + "]. A block holds one marker, and a marker can list several spawners.");
            }
        }
        if (read.size() < markers.length()) {
            errors.add(path + ".markers[" + read.size() + "].position must hold the whole numbers x, y and z.");
        }
    }

    private static void leads(String path, IrisObjectDoor door, List<String> errors) {
        if (IrisObjectDoor.NOWHERE.equals(door.getKind())) {
            errors.add(path + ".kind cannot be '" + IrisObjectDoor.NOWHERE + "', because a door that leads to '" + IrisObjectDoor.NOWHERE + "' leads nowhere.");
        }
        if (door.getLeadsTo().contains(IrisObjectDoor.NOWHERE) && door.getLeadsTo().stream().anyMatch(kind -> !IrisObjectDoor.NOWHERE.equals(kind))) {
            errors.add(path + ".leadsTo lists '" + IrisObjectDoor.NOWHERE + "', which leads nowhere, beside other kinds. Take it out, or keep only it.");
        }
    }
}
