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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.structure.object.IrisObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pieces known by their size, and some by their blocks. */
final class SamplePieces implements PieceCatalog {
    private final Map<String, PieceSize> sizes = new HashMap<>();
    private final Map<String, ParamRange> params = new HashMap<>();
    private final Map<String, List<PieceDoor>> doors = new HashMap<>();
    private final Map<String, IrisObject> objects = new HashMap<>();

    SamplePieces with(String key, int width, int depth, int height) {
        sizes.put(key, new PieceSize(width, depth, height, 0));
        return this;
    }

    /** Lets the object reach this far into the ground. */
    SamplePieces cellar(String key, int below) {
        PieceSize size = sizes.get(key);
        sizes.put(key, new PieceSize(size.width(), size.depth(), size.height(), below));
        return this;
    }

    /** An object with blocks, which stands on the ground only where those do. */
    SamplePieces with(String key, IrisObject object) {
        objects.put(key, object);
        return with(key, object.getW(), object.getD(), object.getH());
    }

    @Override
    public PieceOutline outline(PlannedPiece piece, SiteObjects baked) {
        IrisObject object = objects.get(piece.key());
        return object == null ? PieceOutline.whole(piece.plot()) : PieceOutline.of(PieceBaker.place(object, piece), piece.plot());
    }

    @Override
    public PieceSize size(String key) {
        return sizes.get(key);
    }

    /** Lets the object take a width and a depth from {@code least} up to the size it was given. */
    SamplePieces sized(String key, int least) {
        PieceSize size = sizes.get(key);
        params.put(key + " " + ProceduralInputs.WIDTH, new ParamRange(least, size.width()));
        params.put(key + " " + ProceduralInputs.DEPTH, new ParamRange(least, size.depth()));
        return this;
    }

    SamplePieces doors(String key, IrisObjectDoor... listed) {
        doors.put(key, Arrays.stream(listed).map(door -> PieceDoor.of(door, sizes.get(key))).toList());
        return this;
    }

    @Override
    public List<PieceDoor> doors(String key) {
        return doors.getOrDefault(key, List.of());
    }

    @Override
    public ParamRange param(String key, String name) {
        return params.get(key + " " + name);
    }
}
