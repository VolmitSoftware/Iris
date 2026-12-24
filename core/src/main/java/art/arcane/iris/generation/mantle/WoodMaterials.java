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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.mantle.RecordedChunks.Cell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Tells what carries a tree or a beam from the leaves and vines on it, which hold nothing up. */
final class WoodMaterials {
    private final Map<TreeBlockMaterial, Boolean> known = new ConcurrentHashMap<>();

    /** True as well when nobody recorded what the block is. */
    boolean isWood(Cell cell) {
        return cell.material() == null || known.computeIfAbsent(cell.material(), material -> {
            NativeBlockState state = B.getStateOrNull(material.materialKey(), false);
            return state == null || isWood(state);
        });
    }

    static boolean isWood(NativeBlockState state) {
        return B.isSolid(state) && !B.isLeaves(state);
    }
}
