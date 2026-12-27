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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.PlacedStructurePiece;

import java.util.List;

/** Blocks a layout builds itself instead of taking them from an object of the pack, worked out when the site is baked. */
public interface SiteDrawing {
    /** What the keys of drawn pieces start with. The pack has no object of such a name. */
    String KEY_PREFIX = "drawn:";

    static boolean isDrawnKey(String key) {
        return key != null && key.startsWith(KEY_PREFIX);
    }

    /** @param placed the pieces of the plan before the drawn one, at their places */
    Drawn draw(IrisData data, List<PlacedStructurePiece> placed);

    /** The columns it may dig a way into a cave through, whether or not there is one; null when it digs none. */
    default LayoutBounds ways() {
        return null;
    }

    /** The world heights of its floors from the top down, for a look inside one level at a time. */
    List<Integer> floors();

    /** Its rooms and passages, for a look at each of them alone. */
    List<Place> places();

    /** The space its rooms and passages take, walls included. */
    List<LayoutBox> boxes();

    /** @param object around the drawn piece's position; null when nothing came of it */
    record Drawn(IrisObject object, CaveWorks caves) {
    }

    /**
     * A room or a passage in world positions.
     *
     * @param columns its columns with its walls
     * @param x       the column one stands in to look at it, on the block at {@code floor}
     * @param look    the way one looks from there
     */
    record Place(String name, boolean passage, LayoutBounds columns, int minY, int maxY, int x, int floor, int z, BlockFace look) {
    }
}
