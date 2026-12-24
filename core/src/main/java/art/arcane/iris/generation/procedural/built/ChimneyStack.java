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

import java.util.ArrayList;
import java.util.List;

/**
 * The outside of a chimney of a kind the recipe names.
 *
 * @param width      blocks along the wall
 * @param depth      blocks out from the wall
 * @param shoulder   the last layer of its foot, which is a block wider on both sides
 * @param firstBend  how far it steps along the wall above the roof
 * @param secondBend how far it steps there a second time
 */
record ChimneyStack(int width, int depth, int shoulder, int rise, int firstBend, int secondBend, boolean pots) {
    /** The columns it fills in a layer when its middle is at {@code at}. */
    List<BuildingPlan.Column> columns(BuildingPlan.Column at, WallRun run, int layer) {
        int foot = layer <= shoulder ? 1 : 0;
        int first = -(width - 1) / 2;
        BlockFace along = run.along();
        List<BuildingPlan.Column> columns = new ArrayList<>();
        for (int aside = first - foot; aside < first + width + foot; aside++) {
            for (int out = 0; out < depth; out++) {
                columns.add(at.beside(along, aside).beside(run.out(), out));
            }
        }
        return columns;
    }

    ChimneyStack bent(int first, int second) {
        return new ChimneyStack(width, depth, shoulder, rise, first, second, pots);
    }
}
