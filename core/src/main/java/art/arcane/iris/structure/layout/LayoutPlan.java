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

import art.arcane.iris.pack.value.IrisPosition;

import java.util.List;

/**
 * Everything a layout decided about one site: the objects, the ground under them and the space they take. Planned from
 * the seed and the terrain alone, so finding a site needs no blocks. {@link LayoutDraft} builds it.
 *
 * @param pieces  in the order they are placed; later ones overwrite earlier ones
 * @param walks   the ways up to the entrances of pieces that a path leads to
 * @param bounds  the columns pieces and ground works stay inside
 * @param minY    the lowest world height the plan touches
 * @param maxY    the highest
 * @param known   the position the site is found at, which is where /iris goto leads
 * @param drawing what the layout builds itself, in the place of its drawn piece; null when all pieces are the pack's
 */
public record LayoutPlan(List<PlannedPiece> pieces, GroundWorks ground, List<Walk> walks, LayoutBounds bounds, int minY, int maxY, IrisPosition known,
                         SiteDrawing drawing) {
    public LayoutPlan {
        pieces = List.copyOf(pieces);
        walks = List.copyOf(walks);
    }

    /**
     * The way from the doorstep of a piece to its entrance, laid once the baked object tells where that is.
     *
     * @param door the front door listed for a saved object, turned with it; null when the object itself knows its entrance, if any
     */
    public record Walk(PlannedPiece piece, GroundSurface surface, int width, PieceDoor door) {
    }
}
