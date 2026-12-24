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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.built.BuildBox;

/** A drawn box others stand on: children start in the middle of the layer {@code t} of the way up, on top unless they say. */
record BuiltShape(BuildBox box) implements PartShape {
    @Override
    public PartSpot spotAt(double t) {
        double[] origin = {Math.floorDiv(box.minX() + box.maxX() + 1, 2), box.minY() + Math.round(t * box.height()),
                Math.floorDiv(box.minZ() + box.maxZ() + 1, 2)};
        return new PartSpot(origin, Vectors.UP.clone(), t, length(), Double.NaN);
    }

    @Override
    public double length() {
        return box.height();
    }

    @Override
    public double defaultAt() {
        return TIP;
    }
}
