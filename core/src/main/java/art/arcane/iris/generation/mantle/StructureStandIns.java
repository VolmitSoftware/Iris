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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.layout.SiteDrawing;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.Box;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInPart;

import java.util.ArrayList;
import java.util.List;

/**
 * The structures of the game one of the pack stands in for, and where it stands.
 *
 * @param keys  none when it stands in for nothing
 * @param whole null without keys
 * @param dug   whether it lies underground, where only the chunks it is dug in count, at the heights it has there
 */
record StructureStandIns(List<String> keys, Box whole, List<Box> pieces, boolean dug) {
    static final StructureStandIns NONE = new StructureStandIns(List.of(), null, List.of(), false);
    private static final long PIECE_BYTES = 48L;

    /** @param drawing what the layout built itself; null when all pieces are the pack's */
    static StructureStandIns of(IrisStructure structure, List<PlacedStructurePiece> pieces, SiteDrawing drawing, boolean underground) {
        List<String> keys = IrisStructureLocator.originals(structure);
        if (keys.isEmpty() || pieces.isEmpty()) {
            return NONE;
        }
        List<Box> boxes = new ArrayList<>(pieces.size());
        for (PlacedStructurePiece piece : pieces) {
            if (drawing != null && SiteDrawing.isDrawnKey(piece.getObject().getLoadKey())) {
                drawing.boxes().forEach(box -> boxes.add(new Box(box.columns().minX(), box.minY(), box.columns().minZ(), box.columns().maxX(), box.maxY(), box.columns().maxZ())));
            } else {
                boxes.add(new Box(piece.getMinX(), piece.getMinY(), piece.getMinZ(), piece.getMaxX(), piece.getMaxY(), piece.getMaxZ()));
            }
        }
        return new StructureStandIns(keys, hull(boxes), List.copyOf(boxes), underground);
    }

    void addAt(int chunkX, int chunkZ, List<StandInPart> found) {
        if (keys.isEmpty() || !reaches(whole, chunkX, chunkZ)) {
            return;
        }
        List<Box> here = new ArrayList<>();
        for (Box piece : pieces) {
            if (reaches(piece, chunkX, chunkZ) && here.stream().noneMatch(other -> holds(other, piece))) {
                here.removeIf(other -> holds(piece, other));
                here.add(piece);
            }
        }
        if (dug && here.isEmpty()) {
            return;
        }
        Box around = dug ? hull(here) : whole;
        for (String key : keys) {
            found.add(new StandInPart(key, around, here));
        }
    }

    long heapBytes() {
        return PIECE_BYTES * pieces.size();
    }

    private static Box hull(List<Box> boxes) {
        Box hull = boxes.getFirst();
        for (Box box : boxes) {
            hull = new Box(Math.min(hull.minX(), box.minX()), Math.min(hull.minY(), box.minY()), Math.min(hull.minZ(), box.minZ()),
                    Math.max(hull.maxX(), box.maxX()), Math.max(hull.maxY(), box.maxY()), Math.max(hull.maxZ(), box.maxZ()));
        }
        return hull;
    }

    private static boolean reaches(Box box, int chunkX, int chunkZ) {
        return box.minX() >> 4 <= chunkX && box.maxX() >> 4 >= chunkX && box.minZ() >> 4 <= chunkZ && box.maxZ() >> 4 >= chunkZ;
    }

    private static boolean holds(Box outer, Box inner) {
        return outer.minX() <= inner.minX() && outer.maxX() >= inner.maxX() && outer.minY() <= inner.minY() && outer.maxY() >= inner.maxY()
                && outer.minZ() <= inner.minZ() && outer.maxZ() >= inner.maxZ();
    }
}
