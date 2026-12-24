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

import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.MaterialForms;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;

/**
 * Blocks one above the other on a column, for walls and bridges too long to be one object. They replace whatever is there,
 * ground included, so a run that starts below the ground is a foundation.
 *
 * @param from   the world height of the lowest block
 * @param to     the world height of the highest
 * @param blocks what it is made of; fences, walls and bars connect to what stands beside them
 * @param forms  the cut blocks its material names itself; null when Iris finds them all
 * @param shape  how its blocks are cut and turned
 * @param aged   how much of it is mossy and cracked, from 0 (as the palette has it) to 1 (most of it)
 */
public record GroundRun(int from, int to, IrisMaterialPalette blocks, MaterialForms forms, BlockShape shape, double aged) {
    public GroundRun {
        if (to < from) {
            throw new IllegalArgumentException("A run ends below its start");
        }
    }

    public GroundRun(int from, int to, IrisMaterialPalette blocks, BlockShape shape, double aged) {
        this(from, to, blocks, null, shape, aged);
    }

    public boolean covers(int y) {
        return y >= from && y <= to;
    }
}
