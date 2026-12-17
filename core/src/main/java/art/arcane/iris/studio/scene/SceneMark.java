/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.studio.scene;

import com.google.gson.annotations.SerializedName;

/**
 * A line drawing over a scene's blocks, such as the box around a piece or an arrow for the way a connector faces. Points
 * are in the blocks' coordinates, so the box around the one block at (x, y, z) runs from (x, y, z) to (x + 1, y + 1, z + 1).
 *
 * @param part the part the mark belongs to, lit up with its blocks, or {@link SceneBlocks#NO_PART}
 */
public record SceneMark(Shape shape, Tone tone, int part, double[] from, double[] to) {
    public enum Shape {
        /** An outline from the lowest corner {@code from} to the highest corner {@code to}. */
        @SerializedName("box") BOX,
        /** A line from {@code from} with its head at {@code to}. */
        @SerializedName("arrow") ARROW
    }

    /** What a mark says, which the studio shows as its colour. */
    public enum Tone {
        /** The room a piece takes. */
        @SerializedName("outline") OUTLINE,
        /** A connector that can attach and has nothing attached. */
        @SerializedName("open") OPEN,
        /** A connector another piece attached to. */
        @SerializedName("linked") LINKED,
        /** A connector missing its pool, name or target, which never attaches. */
        @SerializedName("broken") BROKEN,
        /** Where an assembly gave up. */
        @SerializedName("failure") FAILURE,
        /** How far a structure may reach. */
        @SerializedName("limit") LIMIT
    }

    public static SceneMark box(Tone tone, int part, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return new SceneMark(Shape.BOX, tone, part, new double[]{minX, minY, minZ}, new double[]{maxX, maxY, maxZ});
    }

    public static SceneMark arrow(Tone tone, int part, double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        return new SceneMark(Shape.ARROW, tone, part, new double[]{fromX, fromY, fromZ}, new double[]{toX, toY, toZ});
    }

    /** The same mark with {@code offset} taken off both points, as the scene's blocks are when it is encoded. */
    SceneMark movedBack(int[] offset) {
        return new SceneMark(shape, tone, part,
                new double[]{from[0] - offset[0], from[1] - offset[1], from[2] - offset[2]},
                new double[]{to[0] - offset[0], to[1] - offset[1], to[2] - offset[2]});
    }
}
