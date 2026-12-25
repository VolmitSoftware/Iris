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
import art.arcane.iris.structure.layout.IrisObjectDoor;
import art.arcane.iris.structure.layout.IrisObjectDoors;
import art.arcane.iris.structure.layout.PieceCatalog;
import art.arcane.iris.structure.layout.PieceDoor;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The sizes and doors of a pack's saved objects, read from its files alone. */
final class PackDoorCatalog implements PieceCatalog {
    private static final Gson GSON = new Gson();

    private final File packFolder;
    private final Map<String, Optional<PieceSize>> sizes = new HashMap<>();
    private final Map<String, List<PieceDoor>> doors = new HashMap<>();

    PackDoorCatalog(File packFolder) {
        this.packFolder = packFolder;
    }

    /** Null when the header cannot be read, which the check of the object itself reports. */
    @Override
    public PieceSize size(String key) {
        return sizes.computeIfAbsent(key, wanted -> Optional.ofNullable(measured(wanted))).orElse(null);
    }

    private PieceSize measured(String key) {
        try {
            IrisBlockVector size = IrisObject.sampleSize(new File(packFolder, PackValidator.OBJECTS_FOLDER + "/" + key + ".iob"));
            return new PieceSize(size.getBlockX(), size.getBlockZ(), size.getBlockY(), 0);
        } catch (IOException unreadable) {
            return null;
        }
    }

    @Override
    public ParamRange param(String key, String name) {
        return null;
    }

    /** Empty when the list cannot be read, which the check of the doors reports. */
    @Override
    public List<PieceDoor> doors(String key) {
        List<PieceDoor> known = doors.get(key);
        if (known == null) {
            known = listed(key);
            doors.put(key, known);
        }
        return known;
    }

    private List<PieceDoor> listed(String key) {
        File file = new File(packFolder, IrisObjectDoors.FOLDER + "/" + key + ".json");
        PieceSize size = file.isFile() ? size(key) : null;
        JSONObject json = size == null ? null : PackValidationIo.readValue(file) instanceof JSONObject object ? object : null;
        JSONArray listed = json == null ? null : json.optJSONArray("doors");
        List<PieceDoor> doors = new ArrayList<>();
        try {
            for (int index = 0; listed != null && index < listed.length(); index++) {
                doors.add(PieceDoor.of(GSON.fromJson(listed.get(index).toString(), IrisObjectDoor.class), size));
            }
        } catch (JsonParseException malformed) {
            return List.of();
        }
        return doors;
    }
}
