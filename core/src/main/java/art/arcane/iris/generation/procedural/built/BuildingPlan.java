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

import java.util.List;

/**
 * Where everything of one building goes, before a block is placed.
 *
 * @param basement null when there is none
 * @param storeys  the floors above the ground, from the bottom up
 * @param flights  the stairs, the ones out of the basement first when there is one
 * @param hearth   where the fireplace is in the ground floor's outside wall; null for none
 */
record BuildingPlan(BuildingSizes sizes, BuildingOutline outline, BayLines lines, StoreyPlan basement, List<StoreyPlan> storeys,
                    List<StairFlight> flights, WallOpening door, Hearth hearth) {
    /** @param position the block along the run the fire burns in */
    record Hearth(WallRun run, int position) {
    }

    StoreyPlan ground() {
        return storeys.getFirst();
    }

    /** The most blocks of one floor nobody can walk to. */
    int outOfReach() {
        int most = basement == null ? 0 : basement.outOfReach();
        for (StoreyPlan storey : storeys) {
            most = Math.max(most, storey.outOfReach());
        }
        return most;
    }

    /** The wings as they stand on a floor, moved by jetties, tapering and crowns, without the ones that end lower. */
    static List<BuildingWing> wingsAt(BuildingOutline outline, int level, BuildingSizes sizes) {
        return outline.wings().stream().filter(wing -> wing.storeys() > level).map(wing -> standing(outline, wing, level, sizes)).toList();
    }

    private static BuildingWing standing(BuildingOutline outline, BuildingWing wing, int level, BuildingSizes sizes) {
        if (level <= 0 || wing.isAddition()) {
            return wing;
        }
        BuildingWing moved = outline.footprint().onePiece() ? wing.grown(-sizes.setback(wing, level)) : wing;
        return sizes.jetty() == 0 ? moved : moved.forward(sizes.jetty());
    }

    List<BuildingWing> wingsAt(int level) {
        return wingsAt(outline, level, sizes);
    }
}
