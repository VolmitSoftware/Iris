/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.value.IrisPosition;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.stream.DoubleStream;

/** Finds where the mob of a marker stands: on the marker's block, beside it where a shelf or a roof leaves no room, or under a block that hangs. */
public final class MarkerSpot {
    private static final int REACH = 3;
    private static final int DROP = 8;
    private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}};

    private MarkerSpot() {
    }

    /**
     * The block the mob stands on, never outside the marker's chunk; null when there is no room for it.
     *
     * @param top the lowest height the mob's head may not reach
     */
    public static IrisPosition find(IrisPosition marker, int top, Space space) {
        if (marker.getY() + 2 >= top) {
            return null;
        }
        IrisPosition above = up(marker, 1);
        boolean covered = space.at(above) == Room.BLOCKED;
        if (!covered && space.at(up(marker, 2)) != Room.BLOCKED) {
            return marker;
        }
        // A carpet leaves the room of its own block.
        IrisPosition start = covered ? free(marker, space) : space.at(marker) == Room.BLOCKED ? above : marker;
        Room room = space.at(start);
        if (room == Room.BLOCKED) {
            return null;
        }
        Queue<IrisPosition> open = new ArrayDeque<>();
        Set<IrisPosition> seen = new HashSet<>();
        open.add(start);
        seen.add(start);
        for (IrisPosition feet = open.poll(); feet != null; feet = open.poll()) {
            if (space.at(up(feet, 1)) == room && space.at(up(feet, -1)) == Room.BLOCKED) {
                return up(feet, -1);
            }
            for (int[] step : STEPS) {
                IrisPosition next = new IrisPosition(feet.getX() + step[0], feet.getY() + step[1], feet.getZ() + step[2]);
                if (Math.abs(next.getX() - marker.getX()) <= REACH && Math.abs(next.getZ() - marker.getZ()) <= REACH
                        && next.getY() <= above.getY() + REACH && next.getY() >= marker.getY() - DROP && next.getY() + 1 < top
                        && next.getX() >> 4 == marker.getX() >> 4 && next.getZ() >> 4 == marker.getZ() >> 4
                        && space.at(next) == room && seen.add(next)) {
                    open.add(next);
                }
            }
        }
        return null;
    }

    /**
     * How high something lies on a block: on the seat of stairs, on a slab or a carpet; 0 on a block without a body.
     *
     * @param tops the tops of the boxes the block is made of, counted from its bottom
     */
    public static double surface(DoubleStream tops) {
        return tops.min().orElse(0);
    }

    private static IrisPosition free(IrisPosition marker, Space space) {
        IrisPosition below = up(marker, -1);
        for (int side = 0; space.at(below) == Room.BLOCKED && side < 4; side++) {
            IrisPosition beside = new IrisPosition(marker.getX() + STEPS[side][0], marker.getY(), marker.getZ() + STEPS[side][2]);
            if (beside.getX() >> 4 == marker.getX() >> 4 && beside.getZ() >> 4 == marker.getZ() >> 4 && space.at(beside) != Room.BLOCKED) {
                return beside;
            }
        }
        return below;
    }

    private static IrisPosition up(IrisPosition position, int blocks) {
        return new IrisPosition(position.getX(), position.getY() + blocks, position.getZ());
    }

    public enum Room {
        DRY, FLUID, BLOCKED
    }

    @FunctionalInterface
    public interface Space {
        Room at(IrisPosition position);
    }
}
