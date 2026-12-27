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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/** Block helpers for baking procedural objects: whether a palette is set, and reading a state's properties. */
public final class ProceduralBlocks {
    /** The distance vanilla gives a leaf with no wood near enough to keep it. */
    public static final int UNREACHED_LEAF_DISTANCE = 7;

    private ProceduralBlocks() {
    }

    public static boolean paletteSet(IrisMaterialPalette palette) {
        return IrisProceduralBlocks.paletteSet(palette);
    }

    public static boolean hasProperty(NativeBlockState state, String property) {
        return IrisProceduralBlocks.hasProperty(state, property);
    }

    public static String propertyValue(NativeBlockState state, String property) {
        return IrisProceduralBlocks.propertyValue(state, property);
    }
}
