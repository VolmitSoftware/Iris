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

import java.util.Set;

/** Which columns between its walls a room is hollow in, by its floor plan. */
final class RoomOutline {
    private static final double ROUNDING = 0.08D;
    private static final double CROSS_ARM = 0.45D;
    private static final double CUT_CORNER = 0.29D;
    private static final int RING_WALK = 3;
    private static final double RING_SHARE = 0.24D;
    private static final int MIN_CORE = 3;

    private final LayoutBounds inside;
    private final BlockFace ahead;
    private final DungeonRoomShape shape;
    private final boolean rough;
    private final int armX;
    private final int armZ;
    private final int walk;
    /** Whether a basin takes the place of the core of a RING. */
    private final boolean hollow;
    private final Set<BlockFace> ways;

    RoomOutline(DungeonRoom room, Spread spread) {
        this.inside = room.walls().grown(-1);
        this.ahead = room.ahead();
        this.shape = room.design().getShape();
        this.rough = room.isRough();
        this.armX = arm(inside.width(), spread);
        this.armZ = arm(inside.depth(), spread);
        this.walk = walk(inside, spread);
        this.hollow = room.depth() > 0;
        this.ways = room.ways().keySet();
    }

    /** How wide the hall of a cross is that runs through the middle of a side this long. */
    private static int arm(int side, Spread spread) {
        int arm = Math.max(spread.width() + 2, (int) Math.round(side * CROSS_ARM));
        return Math.min(side, (side - arm) % 2 == 0 ? arm : arm + 1);
    }

    private static int walk(LayoutBounds inside, Spread spread) {
        int side = Math.min(inside.width(), inside.depth());
        int walk = Math.max(Math.max(RING_WALK, spread.width()), (int) Math.round(side * RING_SHARE));
        return side - 2 * walk < MIN_CORE ? 0 : walk;
    }

    /** How wide the walk of a RING is; 0 when there is no room for a core. */
    int walk() {
        return shape == DungeonRoomShape.RING ? walk : 0;
    }

    RoomGrid open(long seed) {
        if (shape == DungeonRoomShape.CAVERN) {
            return GrownCave.outline(inside, ways, seed);
        }
        if (shape == DungeonRoomShape.LABYRINTH) {
            return Labyrinth.of(inside, seed);
        }
        RoomGrid open = new RoomGrid(inside, 0);
        open.each((x, z) -> open.set(x, z, isOpen(x, z) ? 1 : 0));
        return open;
    }

    private boolean isOpen(int x, int z) {
        double offX = offX(x);
        double offZ = offZ(z);
        int corner = Math.min(inside.maxX() - x, x - inside.minX()) + Math.min(inside.maxZ() - z, z - inside.minZ());
        return switch (shape) {
            case RECTANGLE, HALL, CAVERN, LABYRINTH -> !rough || corner > 0;
            case OCTAGON -> corner >= Math.round(Math.min(inside.width(), inside.depth()) * CUT_CORNER);
            case ROUND -> round(offX, offZ, 0) <= 1 + ROUNDING;
            case RING -> round(offX, offZ, 0) <= 1 + ROUNDING && (walk == 0 || hollow || !isCore(x, z));
            case CROSS -> isInArm(offX, armX) || isInArm(offZ, armZ);
            case APSE -> beyondApse(x, z) <= 0 || Math.hypot(beyondApse(x, z), aside(x, z)) <= 1 + ROUNDING / 2;
        };
    }

    /** Whether the column belongs to the core of a RING, massive or not. */
    boolean isCore(int x, int z) {
        return walk() > 0 && round(offX(x), offZ(z), walk) <= 1 + ROUNDING;
    }

    /** How far out of the middle a column is on an ellipse {@code less} blocks inside of the room, 1 at its edge. */
    private double round(double offX, double offZ, int less) {
        return Math.pow(offX / (inside.width() / 2D - less), 2) + Math.pow(offZ / (inside.depth() / 2D - less), 2);
    }

    private static boolean isInArm(double off, int arm) {
        return off <= (arm - 1) / 2D;
    }

    double offX(int x) {
        return Math.abs(x - (inside.minX() + inside.maxX()) / 2D);
    }

    double offZ(int z) {
        return Math.abs(z - (inside.minZ() + inside.maxZ()) / 2D);
    }

    /** How far a column is off the line one walks in on, from 0 to 1 at the wall. */
    double aside(int x, int z) {
        return ahead.stepX() == 0 ? offX(x) / (inside.width() / 2D) : offZ(z) / (inside.depth() / 2D);
    }

    /** How far into the half circle of an APSE a column is, from 0 to 1 at the far wall; 0 or less before it. */
    double beyondApse(int x, int z) {
        int length = ahead.stepX() == 0 ? inside.depth() : inside.width();
        int width = inside.width() + inside.depth() - length;
        double radius = Math.min(width / 2D, length / 2D);
        int behind = ahead.stepX() != 0 ? ahead.stepX() > 0 ? x - inside.minX() : inside.maxX() - x
                : ahead.stepZ() > 0 ? z - inside.minZ() : inside.maxZ() - z;
        return (behind + 0.5D - (length - radius)) / radius;
    }

    /** How far a column is off the middle line of the arm of a CROSS it is in, 1 at the wall, the nearer line of two. */
    double asideInArm(int x, int z) {
        double alongZ = isInArm(offX(x), armX) ? offX(x) / (armX / 2D) : 1;
        double alongX = isInArm(offZ(z), armZ) ? offZ(z) / (armZ / 2D) : 1;
        return Math.min(alongZ, alongX);
    }

    /** How far out of the middle a column is, 1 at the walls. */
    double fromMiddle(int x, int z) {
        return Math.sqrt(round(offX(x), offZ(z), 0));
    }
}
