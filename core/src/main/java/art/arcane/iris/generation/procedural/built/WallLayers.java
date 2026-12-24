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

import java.util.ArrayList;
import java.util.List;

/** The outline of a building in every layer of blocks, for walls that move as they rise. */
final class WallLayers {
    private final int groundY;
    private final List<List<BuildingWing>> wings = new ArrayList<>();
    private final List<FloorGrid> outlines = new ArrayList<>();
    private final List<List<WallRun>> runs = new ArrayList<>();

    WallLayers(BuildingOutline outline, BuildingSizes sizes) {
        this.groundY = sizes.raise() - 1;
        for (int layer = 0; layer <= outline.storeys() * sizes.storeyHeight(); layer++) {
            wings.add(BuildingPlan.wingsIn(outline, sizes, layer));
            FloorGrid shell = shellOf(sizes.plot(), wings.getLast());
            outlines.add(shell);
            runs.add(WallRun.around(shell));
        }
    }

    /** The outlines of wings laid over each other, with walls only where one of them ends in the open. */
    static FloorGrid shellOf(BuildBox plot, List<BuildingWing> wings) {
        FloorGrid shell = FloorGrid.over(plot, StoreyPlan.OPEN_AIR);
        shell.each((x, z, ignored) -> {
            if (!isUnder(wings, x, z)) {
                return;
            }
            // Walls that run at an angle may touch by their edges only; square ones have whole corners.
            boolean angled = wings.stream().anyMatch(wing -> !wing.isSquare() && wing.contains(x, z));
            boolean edge = false;
            for (int stepX = -1; stepX <= 1; stepX++) {
                for (int stepZ = -1; stepZ <= 1; stepZ++) {
                    edge |= (!angled || stepX == 0 || stepZ == 0) && !isUnder(wings, x + stepX, z + stepZ);
                }
            }
            shell.set(x, z, edge ? StoreyPlan.WALL : StoreyPlan.INSIDE);
        });
        return shell;
    }

    private static boolean isUnder(List<BuildingWing> wings, int x, int z) {
        for (BuildingWing wing : wings) {
            if (wing.contains(x, z)) {
                return true;
            }
        }
        return false;
    }

    int groundY() {
        return groundY;
    }

    int topY() {
        return groundY + outlines.size() - 1;
    }

    private int layerAt(int y) {
        return Math.clamp(y - groundY, 0, outlines.size() - 1);
    }

    FloorGrid at(int y) {
        return outlines.get(layerAt(y));
    }

    List<BuildingWing> wingsAt(int y) {
        return wings.get(layerAt(y));
    }

    List<WallRun> runsAt(int y) {
        return runs.get(layerAt(y));
    }

    /** Whether the building fills the spot, walls included. */
    boolean covers(int x, int y, int z) {
        return y >= groundY && y <= topY() && at(y).get(x, z) != StoreyPlan.OPEN_AIR;
    }

    /** Whether a wing with more floors than {@code storeys} fills the spot. */
    boolean isTaller(int storeys, int x, int y, int z) {
        return y <= topY() && wingsAt(y).stream().anyMatch(wing -> wing.storeys() > storeys && wing.contains(x, z));
    }

    /** Blocks the outside of the wall stands out at a height from the line the rooms of its floor keep to. */
    int beyond(WallRun run, int position, int y) {
        int out = 0;
        while (covers(run.x(position) + run.out().stepX() * (out + 1), y, run.z(position) + run.out().stepZ() * (out + 1))) {
            out++;
        }
        return out;
    }

    /** The opening as far out in the wall as there is wall beside every block of it. */
    WallOpening outside(WallOpening opening) {
        if (opening.isSlanted()) {
            return opening.movedOut(onSlant(opening));
        }
        int topY = opening.bottom() + opening.height();
        int out = Integer.MAX_VALUE;
        for (int position = opening.start() - 1; position <= opening.end() + 1; position++) {
            for (int y = opening.bottom() - 1; y <= topY; y++) {
                int over = y < opening.bottom() || y == topY ? 1 : 0;
                out = Math.min(out, beyond(opening.run(), position, y) + over);
            }
        }
        return opening.movedOut(out);
    }

    /** How far out glass can stand so that nothing opens between it and the blocks its edges touch. */
    private int onSlant(WallOpening opening) {
        WallRun run = opening.run();
        int out = Integer.MAX_VALUE;
        for (int y = opening.bottom(); y < opening.bottom() + opening.height(); y++) {
            out = Math.min(out, beyond(run, opening.start(), y));
            for (int beside : new int[]{opening.start() - 1, opening.end() + 1}) {
                out = Math.min(out, covers(run.x(beside), y, run.z(beside)) ? beyond(run, beside, y) + 1 : 0);
            }
        }
        for (int y : new int[]{opening.bottom() - 1, opening.bottom() + opening.height()}) {
            out = Math.min(out, beyond(run, opening.start(), y) + 1);
        }
        return out;
    }
}
