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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Objects of a pack as text for Iris Studio. */
public final class StudioObjects {
    static final Comparator<IrisBlockVector> DRAW_ORDER = Comparator.comparingInt(IrisBlockVector::getBlockY)
            .thenComparingInt(position -> position.getBlockX() + position.getBlockZ())
            .thenComparingInt(IrisBlockVector::getBlockX);

    private StudioObjects() {
    }

    /** One line per block, with a line that says {@code variant} before each object. */
    public static String write(List<IrisObject> variants) {
        StringBuilder out = new StringBuilder();
        for (IrisObject variant : variants) {
            out.append("variant\n");
            List<IrisBlockVector> positions = new ArrayList<>();
            variant.getBlocks().keys().forEach(positions::add);
            positions.sort(DRAW_ORDER);
            for (IrisBlockVector position : positions) {
                NativeBlockState block = variant.getBlocks().get(position);
                if (!block.isAir()) {
                    out.append(position.getBlockX()).append(' ').append(position.getBlockY()).append(' ').append(position.getBlockZ())
                            .append(' ').append(block.key()).append('\n');
                }
            }
        }
        return out.toString();
    }
}
