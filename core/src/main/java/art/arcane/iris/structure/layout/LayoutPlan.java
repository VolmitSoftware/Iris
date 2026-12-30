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

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.pack.value.IrisPosition;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything a layout decided about one site: the objects, the ground under them and the space they take. Planned from
 * the seed and the terrain alone, so finding a site needs no blocks. {@link LayoutDraft} builds it.
 *
 * @param pieces  in the order they are placed; later ones overwrite earlier ones
 * @param walks   the ways up to the entrances of pieces that a path leads to
 * @param joints  where walls run into the towers and gates among the pieces
 * @param bounds  the columns pieces and ground works stay inside
 * @param minY    the lowest world height the plan touches
 * @param maxY    the highest
 * @param known   the position the site is found at, which is where /iris goto leads
 * @param goal    the position a map or an eye of ender leads to: the last room of a dungeon, the middle of everything else
 * @param drawing what the layout builds itself, in the place of its drawn piece; null when all pieces are the pack's
 */
public record LayoutPlan(List<PlannedPiece> pieces, GroundWorks ground, List<Walk> walks, List<WallJoint> joints, LayoutBounds bounds, int minY, int maxY,
                         IrisPosition known, IrisPosition goal, SiteDrawing drawing) {
    /** A piece with its plot and what was decided for it. */
    private static final long PIECE_BYTES = HeapBytes.object(3L * Integer.BYTES + Long.BYTES + HeapBytes.references(5L)) + HeapBytes.object(4L * Integer.BYTES)
            + HeapBytes.object(HeapBytes.references(3L));

    public LayoutPlan {
        pieces = List.copyOf(pieces);
        walks = List.copyOf(walks);
        joints = List.copyOf(joints);
    }

    /** About how much memory the plan takes, without its drawing. */
    public long heapBytes() {
        return ground.heapBytes() + HeapBytes.list(pieces.size()) + pieces.size() * PIECE_BYTES + joints.stream().mapToLong(joint -> joint.masonry().heapBytes()).sum();
    }

    /** The columns the site may write in: those it stays inside, and those it may dig a way into a cave through. */
    public LayoutBounds built() {
        LayoutBounds ways = drawing == null ? null : drawing.ways();
        return ways == null ? bounds : bounds.union(ways);
    }

    /** All the space between the lowest and the highest block of the site. */
    LayoutBox space() {
        return new LayoutBox(bounds, minY, maxY);
    }

    /** The rooms and passages of a dungeon and the ground around its way in; empty for any other site. */
    List<LayoutBox> dug() {
        if (!(drawing instanceof DungeonDrawing dungeon)) {
            return List.of();
        }
        List<LayoutBox> dug = new ArrayList<>(dungeon.map().boxes());
        LayoutBounds entrance = ground.bounds();
        if (entrance != null) {
            dug.add(new LayoutBox(entrance, minY, maxY));
        }
        return dug;
    }

    /**
     * The way from the doorstep of a piece to its entrance, laid once the baked object tells where that is.
     *
     * @param door the front door listed for a saved object, turned with it; null when the object itself knows its entrance, if any
     */
    public record Walk(PlannedPiece piece, GroundSurface surface, int width, PieceDoor door) {
    }
}
