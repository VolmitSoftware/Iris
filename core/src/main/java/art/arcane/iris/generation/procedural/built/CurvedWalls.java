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

import java.util.HashMap;
import java.util.Map;

/** The outside of walls that move as they rise: posts and bands that follow them, and steps that round off every layer. */
final class CurvedWalls {
    /** Whether something that stands out from the wall may take a spot. */
    interface Free {
        boolean at(int x, int y, int z);
    }

    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private final BuildingStyle style;
    private final BuildingPlan plan;
    private final WallLayers layers;
    private final Mason mason;
    private final int storeyHeight;
    /** What the posts and bands are painted with, by height and column. */
    private final Map<Integer, Map<Long, BuildRole>> framed = new HashMap<>();

    CurvedWalls(BuildingStyle style, BuildingPlan plan, Mason mason) {
        this.style = style;
        this.plan = plan;
        this.layers = plan.layers();
        this.mason = mason;
        this.storeyHeight = plan.sizes().storeyHeight();
    }

    void drawFrame() {
        BuildingFrame frame = style.frame();
        if (frame == BuildingFrame.NONE) {
            return;
        }
        boolean wooden = frame == BuildingFrame.TIMBER || frame == BuildingFrame.CORNERS;
        for (int y = layers.groundY() + 1; y <= layers.topY(); y++) {
            boolean band = isBand(y);
            for (WallRun run : layers.runsAt(y)) {
                for (int position = 0; band && position < run.length(); position++) {
                    frame(run.x(position), y, run.z(position), frame == BuildingFrame.TIMBER ? BuildRole.FRAME : BuildRole.TRIM, run.along());
                }
            }
            if (!band && frame != BuildingFrame.CORNERS && frame != BuildingFrame.COURSES) {
                drawPosts(y, wooden ? BuildRole.FRAME : BuildRole.TRIM);
            }
            for (WallRun run : layers.runsAt(y)) {
                drawCorner(run, 0, run.firstCorner(), y, wooden, band);
                drawCorner(run, run.length() - 1, run.lastCorner(), y, wooden, band);
            }
        }
    }

    private boolean isBand(int y) {
        int above = y - layers.groundY();
        boolean everyFloor = style.frame() != BuildingFrame.QUOINS && style.frame() != BuildingFrame.PILASTERS;
        return above % storeyHeight == 0 && (everyFloor || above == storeyHeight || y == layers.topY());
    }

    /** The posts between the corners, straight up in a wall that slopes. */
    private void drawPosts(int y, BuildRole role) {
        StoreyPlan storey = plan.storeys().get(Math.min(plan.storeys().size() - 1, (y - layers.groundY()) / storeyHeight));
        if (style.frame() == BuildingFrame.QUOINS) {
            return;
        }
        for (WallRun run : storey.runs()) {
            for (int position : run.posts(storey.lines())) {
                int out = layers.beyond(run, position, y);
                frame(run.x(position) + run.out().stepX() * out, y, run.z(position) + run.out().stepZ() * out, role, BlockFace.UP);
            }
        }
    }

    private void drawCorner(WallRun run, int position, boolean corner, int y, boolean wooden, boolean band) {
        if (!corner || !isSquareAt(run.x(position), y, run.z(position)) || !wooden && band || style.frame() == BuildingFrame.COURSES) {
            return;
        }
        frame(run.x(position), y, run.z(position), wooden ? BuildRole.FRAME : BuildRole.TRIM, BlockFace.UP);
        boolean wide = Math.floorMod(y - layers.groundY(), 2) == (run.along() == BlockFace.EAST ? 1 : 0);
        if (style.frame() == BuildingFrame.QUOINS && wide && run.length() > 4) {
            int beside = position == 0 ? 1 : position - 1;
            frame(run.x(beside), y, run.z(beside), BuildRole.TRIM, BlockFace.UP);
        }
    }

    private void frame(int x, int y, int z, BuildRole role, BlockFace along) {
        mason.beam(x, y, z, role, along);
        framed.computeIfAbsent(y, ignored -> new HashMap<>()).put(column(x, z), role);
    }

    private boolean isSquareAt(int x, int y, int z) {
        for (BuildingWing wing : layers.wingsAt(y)) {
            if (wing.contains(x, z)) {
                return wing.isSquare();
            }
        }
        return false;
    }

    /** Puts steps under every block that stands out over the layer below it, and on every block the layer above stands back from. */
    void roundOff(Free free) {
        for (int y = layers.groundY(); y < layers.topY(); y++) {
            int height = y;
            FloorGrid lower = layers.at(y);
            FloorGrid upper = layers.at(y + 1);
            lower.each((x, z, value) -> {
                boolean below = value != StoreyPlan.OPEN_AIR;
                boolean above = upper.get(x, z) != StoreyPlan.OPEN_AIR;
                if (!below && above && mason.has(x, height + 1, z) && free.at(x, height, z)) {
                    mason.rounding(x, height, z, roleAt(x, height + 1, z), toward(lower, x, z), true);
                } else if (below && !above && !carriesRoof(x, height, z) && mason.has(x, height, z) && free.at(x, height + 1, z)) {
                    mason.rounding(x, height + 1, z, roleAt(x, height, z), toward(upper, x, z), false);
                }
            });
        }
    }

    private BuildRole roleAt(int x, int y, int z) {
        return framed.getOrDefault(y, Map.of()).getOrDefault(column(x, z), y - layers.groundY() > storeyHeight ? BuildRole.UPPER : BuildRole.WALL);
    }

    /** Whether the wing under the spot ends there, so that its roof goes on from it. */
    private boolean carriesRoof(int x, int y, int z) {
        int layer = y - layers.groundY();
        return layer % storeyHeight == 0 && layers.wingsAt(y).stream()
                .anyMatch(wing -> wing.storeys() * storeyHeight == layer && wing.contains(x, z));
    }

    /** The side the walls are on; for a spot off a corner, the one that turns the steps beside it around. */
    static BlockFace toward(FloorGrid outline, int x, int z) {
        for (BlockFace side : SIDES) {
            if (outline.get(x + side.stepX(), z + side.stepZ()) != StoreyPlan.OPEN_AIR) {
                return side;
            }
        }
        for (BlockFace side : SIDES) {
            BlockFace next = side.turned(1);
            if (outline.get(x + side.stepX() + next.stepX(), z + side.stepZ() + next.stepZ()) != StoreyPlan.OPEN_AIR) {
                return side;
            }
        }
        return BlockFace.NORTH;
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
