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
import art.arcane.iris.pack.loading.IrisData;

/**
 * Where and with what a layout is planned.
 *
 * @param y           the height the placement anchored the site at: the ground for a surface site, the start room's floor
 *                    for an underground one
 * @param fixedHeight whether the placement gives the site that height, wherever the ground lies
 * @param radius      how far from the center the plan may reach, in blocks
 * @param seed        the site's own seed; the same one always plans the same site
 * @param entersWater whether the placement lets objects stand in water
 * @param style       the theme and decay the whole site shares; empty when it sets neither
 * @param objects     what the plan bakes of its objects, for the site to use again
 * @param objections  what is wrong with the land here, as far as the planner has looked
 * @param log         takes down how hand-built pieces are joined
 */
public record LayoutContext(IrisData data, int x, int y, int z, boolean fixedHeight, int radius, long seed, boolean entersWater,
                            ProceduralInputs style, LayoutTerrain terrain, PieceCatalog pieces, SiteObjects objects,
                            LayoutObjections objections, JoinLog log) {
    public LayoutContext(IrisData data, int x, int y, int z, int radius, long seed, boolean entersWater,
                         ProceduralInputs style, LayoutTerrain terrain, PieceCatalog pieces) {
        this(data, x, y, z, false, radius, seed, entersWater, style, terrain, pieces, new SiteObjects(data), new LayoutObjections(), JoinLog.NONE);
    }

    /** The same site on land that is looked at another way. */
    LayoutContext on(LayoutTerrain land) {
        return new LayoutContext(data, x, y, z, fixedHeight, radius, seed, entersWater, style, land, pieces, objects, objections, log);
    }

    /** The same site for a layout that only goes on through walls. */
    LayoutContext throughWalls() {
        return new LayoutContext(data, x, y, z, fixedHeight, radius, seed, entersWater, style, terrain, new WallDoors(pieces), objects, objections, log);
    }

    /** Where the object of a piece meets the ground when it is placed on ground of height 0. */
    PieceOutline outline(PlannedPiece piece) {
        return pieces.outline(piece, objects);
    }

    /** Every column the plan may touch. */
    public LayoutBounds reach() {
        return new LayoutBounds(x - radius, z - radius, x + radius, z + radius);
    }

    /** Gives up on the plan for one reason, whatever else is wrong with the land; always null. */
    <T> T refuse(LayoutRefusal reason) {
        objections.clear();
        objections.add(reason);
        return null;
    }

    /** Turns down one spot of many; always null. */
    <T> T skip(LayoutRefusal reason) {
        objections.add(reason);
        return null;
    }
}
