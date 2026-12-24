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

import art.arcane.iris.generation.terrain.IrisMaterialPalette;

/**
 * What a column is finished with.
 *
 * @param top     the block at the finished height; null keeps the biome's own surface
 * @param fill    the blocks that raise the ground under it and show wherever its side is open, like a retaining wall;
 *                null uses the biome's own ground
 * @param planted whether the biome's plants grow on it
 */
public record GroundSurface(IrisMaterialPalette top, IrisMaterialPalette fill, boolean planted) {
    /** Shapes the ground and leaves the biome's surface on it, plants included. */
    public static final GroundSurface NATURAL = new GroundSurface(null, null, true);
    /** The biome's surface with nothing growing on it, for the ground under objects. */
    public static final GroundSurface BARE = new GroundSurface(null, null, false);

    public static GroundSurface paved(IrisMaterialPalette top) {
        return new GroundSurface(top, null, false);
    }

    public GroundSurface withFill(IrisMaterialPalette held) {
        return new GroundSurface(top, held, planted);
    }
}
