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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The shortest way around some pieces of land. */
record TownHull(List<WallCorner> corners) {
    static TownHull around(List<LayoutBounds> lands) {
        List<WallCorner> corners = new ArrayList<>();
        for (LayoutBounds land : lands) {
            corners.add(new WallCorner(land.minX(), land.minZ()));
            corners.add(new WallCorner(land.maxX(), land.minZ()));
            corners.add(new WallCorner(land.minX(), land.maxZ()));
            corners.add(new WallCorner(land.maxX(), land.maxZ()));
        }
        corners.sort(Comparator.comparingInt(WallCorner::x).thenComparingInt(WallCorner::z));
        List<WallCorner> hull = new ArrayList<>(half(corners));
        hull.addAll(half(corners.reversed()));
        return new TownHull(hull);
    }

    /** The way along one side from the first corner to the last, without that one. */
    private static List<WallCorner> half(List<WallCorner> corners) {
        List<WallCorner> half = new ArrayList<>();
        for (WallCorner corner : corners) {
            while (half.size() > 1 && turn(half.get(half.size() - 2), half.getLast(), corner.x(), corner.z()) <= 0) {
                half.removeLast();
            }
            half.add(corner);
        }
        half.removeLast();
        return half;
    }

    /** Positive when a position lies to the left of the way between two corners. */
    private static double turn(WallCorner from, WallCorner to, double x, double z) {
        return (to.x() - from.x()) * (z - from.z()) - (to.z() - from.z()) * (x - from.x());
    }

    double length() {
        double length = 0;
        for (int index = 0; index < corners.size(); index++) {
            WallCorner from = corners.get(index);
            WallCorner to = corners.get((index + 1) % corners.size());
            length += Math.hypot(to.x() - from.x(), to.z() - from.z());
        }
        return length;
    }

    boolean contains(double x, double z) {
        for (int index = 0; index < corners.size(); index++) {
            if (turn(corners.get(index), corners.get((index + 1) % corners.size()), x, z) < 0) {
                return false;
            }
        }
        return true;
    }
}
