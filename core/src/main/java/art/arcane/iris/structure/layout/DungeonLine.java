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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.DungeonLink.Step;

import java.util.ArrayList;
import java.util.List;

/** Draws the middle line of a corridor or a stair, column by column. */
final class DungeonLine {
    private final List<Step> steps = new ArrayList<>();
    private final Spread spread;
    private int x;
    private int z;
    private int floor;
    private BlockFace ahead;

    /** @param x the first column of the line */
    DungeonLine(int x, int z, int floor, BlockFace ahead, Spread spread) {
        this.x = x;
        this.z = z;
        this.floor = floor;
        this.ahead = ahead;
        this.spread = spread;
    }

    DungeonLine forward(int columns) {
        for (int column = 0; column < columns; column++) {
            add(false);
        }
        return this;
    }

    DungeonLine down(int blocks) {
        for (int block = 0; block < blocks; block++) {
            add(true);
            floor--;
        }
        return this;
    }

    /** Goes on to one side, or straight on for 0, after a level piece as long as the corridor is wide. */
    DungeonLine landing(int quarters) {
        forward(spread.high() + 1);
        ahead = ahead.turned(quarters);
        return forward(spread.high() + (quarters == 0 ? 0 : 1));
    }

    /** Turns on the column it reached; what follows has to clear the corner before it goes down. */
    DungeonLine turn(int quarters) {
        ahead = ahead.turned(quarters);
        return this;
    }

    private void add(boolean stair) {
        if (!steps.isEmpty()) {
            x += ahead.stepX();
            z += ahead.stepZ();
        }
        steps.add(new Step(x, z, floor, ahead, stair));
    }

    List<Step> steps() {
        return steps;
    }

    Step last() {
        return steps.getLast();
    }
}
