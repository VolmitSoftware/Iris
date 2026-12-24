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

/** Draws a floor under a roof that is already there: the slopes are its ceiling as far as they come down. */
final class AtticDrawing {
    private static final int DOOR_HEIGHT = 2;

    private AtticDrawing() {
    }

    static void draw(StoreyPlan attic, RoofDrawing roof, Mason mason) {
        attic.shell().each((x, z, value) -> {
            if (value == StoreyPlan.OPEN_AIR) {
                return;
            }
            int endY = Math.min(attic.ceilingY(), roof.undersideY(x, z));
            if (value == StoreyPlan.WALL) {
                fill(mason, x, attic.floorY() + 1, endY, z);
                return;
            }
            if (attic.isHole(x, z)) {
                mason.air(x, attic.floorY(), z);
            }
            for (int y = attic.floorY() + 1; y < endY; y++) {
                mason.room(x, y, z);
            }
            int room = attic.roomAt(x, z);
            if (room == StoreyPlan.INNER_WALL || room == StoreyPlan.DOORWAY) {
                fill(mason, x, attic.floorY() + 1 + (room == StoreyPlan.DOORWAY ? DOOR_HEIGHT : 0), endY, z);
            }
            if (attic.ceilingY() < roof.undersideY(x, z)) {
                mason.full(x, attic.ceilingY(), z, BuildRole.FLOOR);
            }
        });
        for (StoreyPlan.InnerDoor door : attic.innerDoors()) {
            if (door.leaf()) {
                mason.door(door.x(), attic.floorY() + 1, door.z(), BuildRole.DOOR, door.through(), false);
            }
        }
    }

    private static void fill(Mason mason, int x, int fromY, int endY, int z) {
        for (int y = fromY; y < endY; y++) {
            if (!mason.has(x, y, z)) {
                mason.full(x, y, z, BuildRole.INNER);
            }
        }
    }
}
