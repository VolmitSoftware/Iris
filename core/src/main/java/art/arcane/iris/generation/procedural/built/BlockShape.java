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

import java.util.Map;
import java.util.TreeMap;

/**
 * How one placed block is cut and turned.
 *
 * @param form       the member of the material's block family
 * @param facing     the side its {@code facing} or {@code axis} property points to; null leaves it alone
 * @param upper      whether it takes the top or upper half
 * @param properties other block state properties, none of which name a direction, so turning a part leaves them alone
 */
public record BlockShape(BlockForm form, BlockFace facing, boolean upper, Map<String, String> properties) {
    public static final BlockShape FULL = new BlockShape(BlockForm.FULL, null, false, Map.of());

    public BlockShape {
        properties = Map.copyOf(properties);
    }

    public static BlockShape of(BlockForm form) {
        return new BlockShape(form, null, false, Map.of());
    }

    public static BlockShape facing(BlockForm form, BlockFace facing) {
        return new BlockShape(form, facing, false, Map.of());
    }

    public BlockShape onUpperHalf() {
        return new BlockShape(form, facing, true, properties);
    }

    public BlockShape with(String property, String value) {
        Map<String, String> changed = new TreeMap<>(properties);
        changed.put(property, value);
        return new BlockShape(form, facing, upper, changed);
    }

    public BlockShape turned(int quarters) {
        return facing == null || quarters == 0 ? this : new BlockShape(form, facing.turned(quarters), upper, properties);
    }

    /** The shape with left and right swapped, also where a hinge or the corner of a stair names one of them. */
    public BlockShape mirrored() {
        Map<String, String> swapped = new TreeMap<>(properties);
        swapped.replaceAll((property, value) -> value.endsWith("left") ? value.replace("left", "right") : value.replace("right", "left"));
        return new BlockShape(form, facing == null ? null : facing.mirrored(), upper, swapped);
    }
}
