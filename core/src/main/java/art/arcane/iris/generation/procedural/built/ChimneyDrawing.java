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
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Draws a chimney of any width layer by layer, with stairs wherever one layer stands out over the next. */
final class ChimneyDrawing {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** Rows of the fireplace in the wall of its room. */
    private static final int FIREPLACE = 3;
    /** How far the wall behind may curve away before the gap is left open. */
    private static final int GAP = 2;
    private static final int SMOKING = 3;
    /** Sunk one block into the ground. */
    private static final int LOWEST = -1;

    private final BuildingPlan plan;
    private final BuildingPlan.Hearth hearth;
    private final ChimneyStack chimney;
    private final Mason mason;
    private final int floorY;
    private final int roofY;
    private final int topY;

    ChimneyDrawing(BuildingPlan plan, Mason mason, List<RoofDrawing> roofs) {
        this.plan = plan;
        this.hearth = plan.hearth();
        this.chimney = hearth.chimney();
        this.mason = mason;
        this.floorY = plan.ground().floorY();
        this.roofY = roofAround(roofs);
        this.topY = Math.max(floorY + chimney.shoulder() + 1, roofY + chimney.rise());
    }

    /** The highest roof beside the chimney, wherever it bends to. */
    private int roofAround(List<RoofDrawing> roofs) {
        int highest = floorY + FIREPLACE;
        BlockFace along = hearth.run().along();
        for (BuildingPlan.Column column : chimney.columns(hearth.top(), hearth.run(), Integer.MAX_VALUE)) {
            for (int bend : new int[]{0, chimney.firstBend(), chimney.firstBend() + chimney.secondBend()}) {
                BuildingPlan.Column at = column.beside(along, bend);
                for (int stepX = -1; stepX <= 1; stepX++) {
                    for (int stepZ = -1; stepZ <= 1; stepZ++) {
                        for (RoofDrawing roof : roofs) {
                            highest = Math.max(highest, roof.topY(at.x() + stepX, at.z() + stepZ));
                        }
                    }
                }
            }
        }
        return highest;
    }

    /** Returns the height of its highest block. */
    int draw(RNG rng) {
        drawFireplace();
        List<Set<BuildingPlan.Column>> layers = new ArrayList<>();
        for (int y = LOWEST; y <= topY; y++) {
            layers.add(columnsAt(y));
            if (y > LOWEST) {
                link(layers.get(layers.size() - 2), layers.getLast(), y - 1);
            }
        }
        for (int layer = 0; layer < layers.size(); layer++) {
            for (BuildingPlan.Column column : layers.get(layer)) {
                mason.full(column.x(), LOWEST + layer, column.z(), BuildRole.CHIMNEY);
            }
            if (layer > 0) {
                smooth(layers.get(layer - 1), layers.get(layer), LOWEST + layer);
            }
        }
        return drawTop(layers.getLast(), rng);
    }

    /** Widens a layer to the side where the next one is more than a step away from it. */
    private void link(Set<BuildingPlan.Column> below, Set<BuildingPlan.Column> above, int y) {
        BuildingPlan.Column from = null;
        BuildingPlan.Column to = null;
        for (BuildingPlan.Column low : below) {
            for (BuildingPlan.Column high : above) {
                if (from == null || distance(low, high) < distance(from, to)) {
                    from = low;
                    to = high;
                }
            }
        }
        BlockFace along = hearth.run().along();
        while (from != null && distance(from, to) > 1) {
            int aside = (to.x() - from.x()) * along.stepX() + (to.z() - from.z()) * along.stepZ();
            BlockFace out = hearth.run().out();
            int outwards = (to.x() - from.x()) * out.stepX() + (to.z() - from.z()) * out.stepZ();
            from = aside != 0 ? from.beside(along, Integer.signum(aside)) : from.beside(out, Integer.signum(outwards));
            if (!isBuilding(from.x(), y, from.z())) {
                below.add(from);
            }
        }
    }

    private static int distance(BuildingPlan.Column from, BuildingPlan.Column to) {
        return Math.abs(from.x() - to.x()) + Math.abs(from.z() - to.z());
    }

    private void drawFireplace() {
        WallRun run = hearth.run();
        for (int position = Math.max(0, hearth.position() - 1); position <= Math.min(run.length() - 1, hearth.position() + 1); position++) {
            for (int y = floorY + 1; y <= floorY + FIREPLACE; y++) {
                // Through the thick of a wall that moves, up to the chimney.
                for (int out = 0; out == 0 || out <= FIREPLACE + 1 && isBuilding(run.x(position) + out * run.out().stepX(), y, run.z(position) + out * run.out().stepZ()); out++) {
                    mason.full(run.x(position) + out * run.out().stepX(), y, run.z(position) + out * run.out().stepZ(), BuildRole.CHIMNEY);
                }
            }
        }
        int x = run.x(hearth.position());
        int z = run.z(hearth.position());
        mason.exact(x, floorY + 1, z, BuildRole.CHIMNEY, "minecraft:campfire", BlockShape.facing(BlockForm.FULL, run.out().opposite()));
        mason.stairsUnder(x, floorY + 2, z, BuildRole.CHIMNEY, run.out());
    }

    /** What the chimney fills at a height, and the gaps between it and a round wall behind it. */
    private Set<BuildingPlan.Column> columnsAt(int y) {
        WallRun run = hearth.run();
        int layer = Math.max(0, y - floorY);
        int above = topY - roofY;
        int bend = (y > roofY + above / 3 ? chimney.firstBend() : 0) + (y > roofY + above * 2 / 3 ? chimney.secondBend() : 0);
        Set<BuildingPlan.Column> columns = new HashSet<>();
        for (BuildingPlan.Column column : chimney.columns(hearth.at(layer).beside(run.along(), bend), run, layer)) {
            if (isBuilding(column.x(), y, column.z())) {
                continue;
            }
            columns.add(column);
            int gap = 1;
            while (gap <= GAP && !isBuilding(column.beside(run.out(), -gap).x(), y, column.beside(run.out(), -gap).z())) {
                gap++;
            }
            for (int in = 1; gap <= GAP && in < gap; in++) {
                columns.add(column.beside(run.out(), -in));
            }
        }
        return columns;
    }

    /** Whether a wall or a room of the building is at the spot. */
    private boolean isBuilding(int x, int y, int z) {
        if (plan.layers() != null) {
            return y < floorY ? plan.layers().at(floorY).get(x, z) != StoreyPlan.OPEN_AIR : plan.layers().covers(x, y, z);
        }
        if (y < floorY) {
            return plan.ground().shell().get(x, z) != StoreyPlan.OPEN_AIR;
        }
        return plan.storeys().stream().anyMatch(storey -> y >= storey.floorY() && y <= storey.ceilingY() && storey.shell().get(x, z) != StoreyPlan.OPEN_AIR);
    }

    /** Stairs on what a layer leaves of the one below it, and upside down under what it stands out. */
    private void smooth(Set<BuildingPlan.Column> below, Set<BuildingPlan.Column> here, int y) {
        for (BuildingPlan.Column column : below) {
            BlockFace side = here.contains(column) ? null : toward(column, here);
            if (side != null && isOpen(column, y)) {
                mason.stairs(column.x(), y, column.z(), BuildRole.CHIMNEY, side);
            }
        }
        for (BuildingPlan.Column column : here) {
            BlockFace side = below.contains(column) ? null : toward(column, below);
            if (side != null && isOpen(column, y - 1)) {
                mason.stairsUnder(column.x(), y - 1, column.z(), BuildRole.CHIMNEY, side);
            }
        }
    }

    private static BlockFace toward(BuildingPlan.Column from, Set<BuildingPlan.Column> columns) {
        for (BlockFace side : SIDES) {
            if (columns.contains(from.beside(side, 1))) {
                return side;
            }
        }
        return null;
    }

    private boolean isOpen(BuildingPlan.Column column, int y) {
        return plan.sizes().plot().contains(column.x(), 0, column.z()) && !mason.has(column.x(), y, column.z()) && !isBuilding(column.x(), y, column.z());
    }

    private int drawTop(Set<BuildingPlan.Column> top, RNG rng) {
        WallRun run = hearth.run();
        BuildingPlan.Column middle = hearth.top().beside(run.along(), chimney.firstBend() + chimney.secondBend());
        if (chimney.width() > 1) {
            for (BuildingPlan.Column column : top) {
                for (BlockFace side : SIDES) {
                    BuildingPlan.Column beside = column.beside(side, 1);
                    if (!top.contains(beside) && isOpen(beside, topY)) {
                        mason.stairsUnder(beside.x(), topY, beside.z(), BuildRole.CHIMNEY, side.opposite());
                    }
                }
            }
        }
        boolean smokes = chimney.width() >= SMOKING && chimney.depth() > 1;
        if (smokes) {
            // Sunk into the top on the side of the roof, where only its smoke shows.
            mason.exact(middle.x(), topY, middle.z(), BuildRole.CHIMNEY, "minecraft:campfire", BlockShape.facing(BlockForm.FULL, run.out()));
        }
        int highest = topY;
        for (BuildingPlan.Column column : chimney.columns(middle, run, Integer.MAX_VALUE)) {
            boolean pot = chimney.width() == 1 || chimney.pots() && !(smokes && column.equals(middle));
            int height = !pot ? 0 : chimney.pots() ? 1 + rng.i(2) : 1;
            for (int up = 1; up <= height; up++) {
                mason.put(column.x(), topY + up, column.z(), BuildRole.CHIMNEY, BlockShape.of(BlockForm.WALL));
            }
            highest = Math.max(highest, topY + height);
        }
        return highest;
    }
}
