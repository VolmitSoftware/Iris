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

import java.util.Arrays;

/** What was wrong with the spots a planner looked at, to tell why it found none. */
public final class LayoutObjections {
    private final int[] spots = new int[LayoutRefusal.values().length];

    public void add(LayoutRefusal reason) {
        spots[reason.ordinal()]++;
    }

    /** How many more spots the land has refused than the objects of the layout itself have. */
    int byLand() {
        return Arrays.stream(spots).sum() - 2 * spots[LayoutRefusal.NO_ROOM.ordinal()];
    }

    /** Forgets what was wrong so far, when a planner did find ground and goes on to its objects. */
    void clear() {
        Arrays.fill(spots, 0);
    }

    /** What was wrong with most of the spots. */
    LayoutRefusal most() {
        LayoutRefusal most = LayoutRefusal.NO_ROOM;
        for (LayoutRefusal reason : LayoutRefusal.values()) {
            most = spots[reason.ordinal()] > spots[most.ordinal()] ? reason : most;
        }
        return most;
    }
}
