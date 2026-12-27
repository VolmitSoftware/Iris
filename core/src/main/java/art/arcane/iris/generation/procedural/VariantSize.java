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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.structure.object.IrisObject;

/**
 * The room a variant takes. It is centered on x and z.
 *
 * @param height  how many layers its blocks take
 * @param lowest  the height of its lowest layer, from the middle of the object
 * @param highest the height of its highest layer
 * @param shaped  whether it only turns by quarters
 */
public record VariantSize(int width, int height, int depth, int lowest, int highest, boolean shaped) {
    static VariantSize of(IrisObject variant) {
        VectorMap.Box blocks = variant.getBlocks().box();
        return new VariantSize(variant.getW(), variant.getH(), variant.getD(), blocks.minY(), blocks.maxY(),
                variant.getDetails() != null && variant.getDetails().shaped());
    }
}
