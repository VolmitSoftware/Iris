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

import art.arcane.iris.generation.procedural.part.PartNoise;

/** How high the rooms with a ceiling of their own are over every column. */
final class RoomCeiling {
    /** The walls under a curved ceiling take at least this share of the height. */
    private static final double SPRING = 0.45D;
    private static final int LOWEST = 3;
    private static final int ROCK_PATCH = 3;
    private static final double ROCK_SHARE = 0.4D;
    private static final long ROCK_SALT = 61L;

    private RoomCeiling() {
    }

    static RoomGrid tops(DungeonRoom room, DungeonFloor floor, RoomOutline outline) {
        LayoutBounds inside = floor.inside();
        int height = room.height();
        RoomGrid tops = new RoomGrid(inside, height);
        DungeonCeiling ceiling = room.design().getCeiling();
        int least = Math.min(height, Math.max(LOWEST, floor.gallery() == null ? room.doorHeight() + 1 : floor.gallery().up() + Gallery.HEADROOM));
        if (ceiling == null || ceiling == DungeonCeiling.FLAT || ceiling == DungeonCeiling.BEAMS || least == height) {
            return tops;
        }
        if (ceiling == DungeonCeiling.ROCK) {
            int most = Math.max(least, (int) Math.round(height * (1 - ROCK_SHARE)));
            tops.each((x, z) -> {
                double low = Math.max(0, PartNoise.patches(x, 0, z, ROCK_PATCH, floor.seed() + ROCK_SALT) - 0.35D) / 0.65D;
                tops.set(x, z, height - (int) Math.round(low * (height - most)));
            });
            return tops;
        }
        int spring = Math.max(least, (int) Math.round(height * SPRING));
        RoomGrid depths = floor.shape() == DungeonRoomShape.RING || floor.shape() == DungeonRoomShape.LABYRINTH ? RoomGrid.depths(inside, floor::isOpen) : null;
        int[] deepest = {1};
        if (depths != null) {
            depths.each((x, z) -> deepest[0] = Math.max(deepest[0], depths.get(x, z)));
        }
        tops.each((x, z) -> {
            double aside = depths != null ? 1 - (depths.get(x, z) - 0.5D) / deepest[0] : ceiling == DungeonCeiling.DOME ? outline.fromMiddle(x, z) : aside(floor.shape(), outline, x, z);
            tops.set(x, z, spring + (int) Math.round((height - spring) * Math.sqrt(1 - Math.min(1, aside * aside))));
        });
        return tops;
    }

    private static double aside(DungeonRoomShape shape, RoomOutline outline, int x, int z) {
        double aside = outline.aside(x, z);
        return switch (shape) {
            case CROSS -> outline.asideInArm(x, z);
            case APSE -> Math.hypot(aside, Math.max(0, outline.beyondApse(x, z)));
            default -> aside;
        };
    }
}
