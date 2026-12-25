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
import art.arcane.iris.generation.procedural.ProceduralInputs;
import org.jetbrains.annotations.Nullable;

/**
 * One object a layout places, decided without baking it.
 *
 * @param key    a procedural object, or a saved object
 * @param x      where the object's origin goes: the middle of its footprint
 * @param y      the first layer above the ground it stands on
 * @param front  the side its front faces; objects are drawn with their front to the south
 * @param inputs what the layout decided for it; empty takes a pooled variant
 * @param seed   picks the variant, or seeds the bake
 * @param plot   the columns it may cover
 * @param level  the ground {@code y} belongs to when each of its columns goes up or down with its own; null when it stays whole
 */
public record PlannedPiece(String key, int x, int y, int z, BlockFace front, ProceduralInputs inputs, long seed, LayoutBounds plot, @Nullable Integer level) {
    /** An object that stays whole. */
    public PlannedPiece(String key, int x, int y, int z, BlockFace front, ProceduralInputs inputs, long seed, LayoutBounds plot) {
        this(key, x, y, z, front, inputs, seed, plot, null);
    }

    /**
     * A column in front of the piece, like {@code 1, 0} for its doorstep.
     *
     * @param ahead    blocks out from the front row of its plot, which is 0
     * @param sideways blocks to the right of its middle, looking the way it faces
     */
    public int columnX(int ahead, int sideways) {
        return x + front.stepX() * (frontRow() + ahead) + front.turned(1).stepX() * sideways;
    }

    public int columnZ(int ahead, int sideways) {
        return z + front.stepZ() * (frontRow() + ahead) + front.turned(1).stepZ() * sideways;
    }

    int ahead(int columnX, int columnZ) {
        return (columnX - x) * front.stepX() + (columnZ - z) * front.stepZ() - frontRow();
    }

    int sideways(int columnX, int columnZ) {
        return (columnX - x) * front.turned(1).stepX() + (columnZ - z) * front.turned(1).stepZ();
    }

    private int frontRow() {
        return switch (front) {
            case NORTH -> z - plot.minZ();
            case EAST -> plot.maxX() - x;
            case WEST -> x - plot.minX();
            default -> plot.maxZ() - z;
        };
    }
}
