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

import java.util.List;

/**
 * How the walls of a building move as they rise: they lean to one side, sway about and swell.
 *
 * @param layers one entry for each layer of blocks from the ground floor's own up to the roof; empty when the walls stand straight
 */
record WallCurve(List<LayerShift> layers) {
    static final WallCurve STRAIGHT = new WallCurve(List.of());

    boolean isStraight() {
        return layers.isEmpty();
    }

    LayerShift at(int layer) {
        return layers.isEmpty() || layer <= 0 ? LayerShift.NONE : layers.get(Math.min(layer, layers.size() - 1));
    }

    /** Blocks a layer stands out over the ground on one side; negative where it stands back. */
    int reach(BlockFace side, int layer) {
        LayerShift shift = at(layer);
        return shift.wider() + side.stepX() * shift.east() + side.stepZ() * shift.south();
    }
}
