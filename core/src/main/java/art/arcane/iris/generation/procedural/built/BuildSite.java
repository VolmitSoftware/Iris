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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;

import java.util.List;

/**
 * Where a built part puts its blocks. Positions are blocks from the part's own origin: y = 0 is the first layer above
 * the ground, x runs east and z south. Every built part is drawn with its front to the south; {@link #turned} gives a
 * site that turns whatever is drawn on it.
 */
public interface BuildSite {
    boolean has(int x, int y, int z);

    /** Whether a block stands there that is not cut to a form, so something can be fixed to any side of it. */
    boolean isUncut(int x, int y, int z);

    /** Places a block unless the part's density thins it out. Returns whether it was placed. */
    boolean put(int x, int y, int z, BuildBlock block);

    /** Takes away the block there. Only below the ground the object stands on is the terrain dug out as well. */
    void remove(int x, int y, int z);

    /** Empties the position and keeps it empty, carving the terrain there when the object is placed. */
    void clear(int x, int y, int z);

    /** Keeps the block there through any wear and the space over it open, so people can still walk there. */
    void spare(int x, int y, int z);

    /** Names a spot in a room, which nothing that grows on the ground or on walls gets into. */
    default void indoors(int x, int y, int z) {
    }

    /** Names the tops of the corners of one building, each as x, y and z. One of them outlasts its other walls. */
    void corners(List<int[]> tops);

    /** Names a spot hosts look for, like {@link art.arcane.iris.structure.object.ObjectAnchor#ENTRANCE}. */
    void anchor(String name, int x, int y, int z, BlockFace facing);

    /** Whether what the condition asks of this variant is so. */
    boolean holds(ProceduralCondition condition);

    /** The box the parent part fills, in this site's positions; null when the parent has none. */
    BuildBox parent();

    /** The box of these sizes that stands on y = 0, centered on x and z once this site has turned it. */
    default BuildBox standing(int width, int height, int depth) {
        return BuildBox.standing(width, height, depth);
    }

    default BuildSite turned(int quarters) {
        return Math.floorMod(quarters, 4) == 0 ? this : new TurnedSite(this, Math.floorMod(quarters, 4), 0, 0, 0);
    }

    default BuildSite mirrored() {
        return new MirroredSite(this);
    }

    default BuildSite movedBy(int x, int y, int z) {
        return x == 0 && y == 0 && z == 0 ? this : new TurnedSite(this, 0, x, y, z);
    }
}
