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

/** Draws balconies that run all the way around a tower: a round floor with a railing on a hollow, rounded stone. */
final class GalleryDrawing {
    /** How far it reaches out: the railing and two blocks to walk on, which leave a way through at the slanted sides. */
    static final int REACH = 3;
    /** Rows a railing and people on the gallery take. */
    private static final int HEADROOM = 2;
    /** Windows this high may lose a row to the stone under a gallery. */
    private static final int TALL_WINDOW = 3;
    /** Fewer half blocks than this make no slab. */
    private static final int LEAST_HALVES = 2;
    private static final double QUARTER = 0.25;

    private final BuildingPlan plan;
    private final Mason mason;
    private final CurvedWalls.Free free;
    private final OrielDrawing.Glass kept;

    /**
     * @param kept takes note of the spots that people on a gallery need
     */
    GalleryDrawing(BuildingPlan plan, Mason mason, CurvedWalls.Free free, OrielDrawing.Glass kept) {
        this.plan = plan;
        this.mason = mason;
        this.free = free;
        this.kept = kept;
    }

    void draw(StoreyPlan storey) {
        BuildingWing tower = (plan.layers() == null ? plan.wingsAt(storey.level()) : plan.layers().wingsAt(storey.floorY())).getFirst();
        BuildingWing edge = tower.grown(REACH);
        FloorGrid floor = FloorGrid.over(plan.sizes().plot(), 0);
        floor.each((x, z, ignored) -> floor.set(x, z, edge.contains(x, z) && free.at(x, storey.floorY(), z) ? 1 : 0));
        int rows = rowsUnder(storey);
        for (int down = 0; down <= rows; down++) {
            int y = storey.floorY() - down;
            int row = down;
            floor.each((x, z, isFloor) -> {
                if (isFloor == 0 || row > 0 && (!free.at(x, y, z) || !mason.has(x, y + 1, z))) {
                    return;
                }
                int halves = halvesIn(tower, rows + 1, x, z, row);
                if (row == 0) {
                    halves |= BlockCut.bit(0, 0, 1) | BlockCut.bit(1, 0, 1) | BlockCut.bit(0, 1, 1) | BlockCut.bit(1, 1, 1);
                }
                if (Integer.bitCount(halves) >= LEAST_HALVES) {
                    mason.put(x, y, z, BuildRole.TRIM, BlockCut.of(halves, false, true));
                }
            });
        }
        floor.each((x, z, isFloor) -> {
            if (!edge.contains(x, z) || isWalled(storey, x, z)) {
                return;
            }
            if (isFloor == 1 && isRim(edge, x, z) && free.at(x, storey.floorY() + 1, z)) {
                mason.put(x, storey.floorY() + 1, z, BuildRole.FINIAL, BlockShape.of(BlockForm.FENCE));
            }
            for (int up = 1; up <= HEADROOM; up++) {
                if (!mason.has(x, storey.floorY() + up, z)) {
                    mason.air(x, storey.floorY() + up, z);
                }
                kept.before(x, storey.floorY() + up, z);
            }
        });
    }

    /** Rows of stone under the floor, down to the windows of the floor below. */
    private int rowsUnder(StoreyPlan storey) {
        int glass = Math.clamp(plan.sizes().glass(), 1, Math.max(1, storey.height() - 2));
        return Math.clamp(storey.height() - 2 - glass + (glass >= TALL_WINDOW ? 1 : 0), 1, REACH);
    }

    /** What the stone fills of a block: a quarter of an ellipse from the edge of the floor down to the wall. */
    private static int halvesIn(BuildingWing tower, int thickness, int x, int z, int down) {
        double fromX = x - (tower.minX() + tower.maxX()) / 2D;
        double fromZ = z - (tower.minZ() + tower.maxZ()) / 2D;
        int halves = 0;
        for (int up = 0; up <= 1; up++) {
            double depth = (down + (up == 1 ? QUARTER : 1 - QUARTER)) / thickness;
            double radius = tower.width() / 2D + REACH * Math.sqrt(1 - depth * depth);
            for (int east = 0; east <= 1; east++) {
                for (int south = 0; south <= 1; south++) {
                    if (tower.shape().inward(fromX + (east - 0.5) / 2, fromZ + (south - 0.5) / 2, radius) >= 0) {
                        halves |= BlockCut.bit(east, south, up);
                    }
                }
            }
        }
        return halves;
    }

    /** Whether the balcony ends beside the spot. */
    private boolean isRim(BuildingWing edge, int x, int z) {
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepZ = -1; stepZ <= 1; stepZ++) {
                if (!edge.contains(x + stepX, z + stepZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the building stands on the floor of the balcony there. */
    private boolean isWalled(StoreyPlan storey, int x, int z) {
        return storey.shell().get(x, z) != StoreyPlan.OPEN_AIR || plan.layers() != null && plan.layers().covers(x, storey.floorY() + 1, z);
    }
}
