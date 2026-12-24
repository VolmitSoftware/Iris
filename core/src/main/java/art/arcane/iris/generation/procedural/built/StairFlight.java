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
 * Stairs from one floor to the next.
 *
 * @param lowerFloorY the height of the floor blocks it starts from
 * @param steps       the way up, one block higher each; the last is level with the floor above. A ladder has a single one
 * @param entryX      where someone stands before the first step
 * @param landingX    where someone stands after the last
 */
record StairFlight(int lowerFloorY, int climb, boolean ladder, List<Step> steps, int entryX, int entryZ, int landingX, int landingZ) {
    /** Free blocks above a step, so climbing never bumps a head. */
    static final int HEADROOM = 3;

    /** @param up the way up, which the tall side of the stair faces; for a ladder the wall it hangs on */
    record Step(int x, int z, BlockFace up) {
    }

    /** Whether the floor above is open over the step. */
    boolean opens(int step) {
        return ladder || step + 1 + HEADROOM >= climb;
    }

    boolean sameWay(StairFlight other) {
        return other != null && !ladder && steps.equals(other.steps);
    }
}
