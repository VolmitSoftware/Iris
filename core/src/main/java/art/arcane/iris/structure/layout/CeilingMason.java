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

/** Builds the ceilings of the rooms of a dungeon, and what hangs from them. */
final class CeilingMason {
    private static final int VAULTED_WIDTH = 7;
    private static final int VAULTED_HEIGHT = 6;
    private static final int RIB_STEP = 4;
    private static final int LIGHT_SPACING = 7;
    private static final int LIGHT_STRAY = 2;
    /** Lamps hang down to this height over the floor in tall rooms. */
    private static final int LIGHT_HEIGHT = 5;
    private static final double DARK = 0.6D;
    private static final double STONES = 0.09D;
    private static final int STONE_CLEARANCE = 4;
    private static final int LONGEST_STONE = 4;
    private static final long LIGHT_SALT = 29L;
    private static final long STONE_SALT = 33L;

    private final DungeonMason mason;
    private final DungeonMaterials materials;
    private final double lit;

    CeilingMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.lit = mason.set.layout.getLights() * (1 - DARK * mason.set.decay);
    }

    void build(DungeonRoom room, DungeonFloor plan) {
        DungeonCeiling ceiling = room.design().getCeiling();
        boolean cave = plan.shape() == DungeonRoomShape.CAVERN;
        if (ceiling == null && !cave) {
            if (!room.isRough()) {
                vault(room, plan);
            }
        } else if (ceiling == DungeonCeiling.VAULT || ceiling == DungeonCeiling.DOME) {
            curve(room, plan, ceiling == DungeonCeiling.VAULT && !cave);
        } else if (ceiling == DungeonCeiling.BEAMS) {
            beams(room, plan);
        } else if (ceiling != DungeonCeiling.FLAT) {
            hangingRock(room, plan);
        }
    }

    private void vault(DungeonRoom room, DungeonFloor plan) {
        int top = room.floor() + room.height();
        boolean high = Math.min(plan.inside().width(), plan.inside().depth()) >= VAULTED_WIDTH && room.height() >= VAULTED_HEIGHT;
        DungeonMason.Solid wall = (x, y, z) -> !mason.isOpen(x, y, z);
        if (high) {
            plan.each((x, z) -> {
                if (isEdge(plan, x, z)) {
                    mason.put(x, top, z, materials.ceiling());
                    mason.cornice(x, top - 1, z, wall);
                }
            });
            plan.each((x, z) -> {
                if (!isEdge(plan, x, z)) {
                    mason.cornice(x, top, z, (nearX, y, nearZ) -> !plan.isOpen(nearX, nearZ) || isEdge(plan, nearX, nearZ));
                }
            });
        } else {
            plan.each((x, z) -> mason.cornice(x, top, z, wall));
        }
    }

    private static boolean isEdge(DungeonFloor plan, int x, int z) {
        for (int nearX = -1; nearX <= 1; nearX++) {
            for (int nearZ = -1; nearZ <= 1; nearZ++) {
                if (!plan.isOpen(x + nearX, z + nearZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Lines a vault or a dome and rounds its steps with stairs upside down. */
    private void curve(DungeonRoom room, DungeonFloor plan, boolean ribbed) {
        plan.each((x, z) -> {
            int highest = plan.top(x, z);
            for (int[] step : RoomGrid.AROUND) {
                highest = Math.max(highest, plan.top(x + step[0], z + step[1], 0));
            }
            boolean rib = ribbed && isRibRow(plan, x, z);
            for (int up = plan.top(x, z) + 1; up <= highest + 1; up++) {
                mason.inlay(x, room.floor() + up, z, rib ? materials.trim() : materials.ceiling());
            }
        });
        plan.each((x, z) -> {
            if (!plan.isPillar(x, z)) {
                boolean rib = ribbed && isRibRow(plan, x, z);
                mason.cornice(x, room.floor() + plan.top(x, z), z, (nearX, y, nearZ) -> !mason.isOpen(nearX, y, nearZ), rib);
            }
        });
    }

    /** Whether a band runs across the ceiling here: every few blocks to either side of the middle. */
    private static boolean isRibRow(DungeonFloor plan, int x, int z) {
        return plan.rowsOffMiddle(x, z) % RIB_STEP == 0;
    }

    private void beams(DungeonRoom room, DungeonFloor plan) {
        BlockFace across = room.ahead().turned(1);
        int top = room.floor() + room.height();
        plan.each((x, z) -> {
            if (!isRibRow(plan, x, z)) {
                return;
            }
            mason.put(x, top, z, materials.beam(across));
            for (BlockFace side : new BlockFace[]{across, across.opposite()}) {
                if (room.height() > VAULTED_HEIGHT - 1 && !plan.isOpen(x + side.stepX(), z + side.stepZ()) && !mason.isOpen(x + side.stepX(), top - 1, z + side.stepZ())) {
                    mason.put(x, top - 1, z, materials.bracket(side));
                }
            }
        });
    }

    /** Stones that hang from the ceiling, longer where it is high, with a thinner tip. */
    private void hangingRock(DungeonRoom room, DungeonFloor plan) {
        plan.each((x, z) -> {
            int top = plan.top(x, z);
            int free = top - plan.standing(x, z) - STONE_CLEARANCE;
            double roll = mason.roll(x, 0, z, STONE_SALT);
            if (free <= 0 || roll >= STONES || plan.isPillar(x, z)) {
                return;
            }
            int length = 1 + (int) (roll / STONES * Math.min(LONGEST_STONE, free));
            for (int down = 0; down < Math.min(length, free); down++) {
                int y = room.floor() + top - down;
                mason.put(x, y, z, down == Math.min(length, free) - 1 ? materials.tip() : room.isRough() ? materials.heap() : materials.ceiling());
            }
        });
    }

    void lights(DungeonRoom room, DungeonFloor plan) {
        LayoutBounds inside = plan.inside();
        int across = Math.max(1, Math.round(inside.width() / (float) LIGHT_SPACING));
        int along = Math.max(1, Math.round(inside.depth() / (float) LIGHT_SPACING));
        for (int column = 0; column < across; column++) {
            for (int row = 0; row < along; row++) {
                int x = inside.minX() + (int) Math.floor((column + 0.5D) * inside.width() / across);
                int z = inside.minZ() + (int) Math.floor((row + 0.5D) * inside.depth() / along);
                if (plan.isPlain()) {
                    int y = room.floor() + room.height();
                    if (plan.isOpen(x, z) && !mason.isBuilt(x, y, z) && mason.roll(x, y, z, LIGHT_SALT) < lit) {
                        mason.put(x, y, z, DungeonMaterials.light(true));
                    }
                } else if (mason.roll(x, room.floor() + room.height(), z, LIGHT_SALT) < lit) {
                    hang(room, plan, x, z);
                }
            }
        }
    }

    /** A lamp near a column, on a chain where the ceiling is high. */
    private void hang(DungeonRoom room, DungeonFloor plan, int x, int z) {
        for (int stray = 0; stray <= LIGHT_STRAY; stray++) {
            for (int nearX = x - stray; nearX <= x + stray; nearX++) {
                for (int nearZ = z - stray; nearZ <= z + stray; nearZ++) {
                    if (!plan.isOpen(nearX, nearZ) || plan.isPillar(nearX, nearZ)) {
                        continue;
                    }
                    int ground = plan.standing(nearX, nearZ);
                    int top = plan.top(nearX, nearZ);
                    while (top > ground + LIGHT_HEIGHT - 2 && mason.isBuilt(nearX, room.floor() + top, nearZ)) {
                        top--;
                    }
                    int height = Math.min(top, LIGHT_HEIGHT + ground);
                    if (height < ground + 3 || mason.isCut(nearX, room.floor() + top + 1, nearZ)) {
                        continue;
                    }
                    for (int up = height + 1; up <= top; up++) {
                        mason.put(nearX, room.floor() + up, nearZ, DungeonMaterials.chain());
                    }
                    mason.put(nearX, room.floor() + height, nearZ, DungeonMaterials.light(true));
                    return;
                }
            }
        }
    }
}
