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
import java.util.Arrays;
import java.util.List;

/**
 * Leads a loop straight across the bays it runs around.
 *
 * @param loop   places close together, each joined to the next and the last one to the first
 * @param widest how wide the mouth of a bay may be, in blocks
 * @param ground what a straight way across has to keep off
 */
record BayFill(List<WallCorner> loop, int widest, WallLoop.Ground ground) {
    /** How far a way across may pass outside the loop, in blocks. */
    private static final double OUTSIDE = 0.5D;
    private static final double SHORTER = 0.5D;

    /** The shortest loop over places of this one that leaves nothing of it outside. */
    List<WallCorner> filled() {
        int size = loop.size();
        int first = outermost();
        double way = WallLoop.area(loop) > 0 ? 1 : -1;
        double[] lengths = new double[size + 1];
        int[] before = new int[size + 1];
        Arrays.fill(lengths, Double.MAX_VALUE);
        lengths[0] = 0;
        for (int from = 0; from < size; from++) {
            WallCorner start = at(first + from);
            for (int to = from + 1; to <= size; to++) {
                WallCorner end = at(first + to);
                double across = Math.hypot(end.x() - start.x(), end.z() - start.z());
                boolean isStep = to == from + 1;
                if (lengths[from] + across < lengths[to] - (isStep ? 0 : SHORTER) && (isStep || across <= widest && isBay(first + from, first + to, across, way) && isClear(start, end))) {
                    lengths[to] = lengths[from] + across;
                    before[to] = from;
                }
            }
        }
        List<WallCorner> filled = new ArrayList<>();
        for (int place = before[size]; place > 0; place = before[place]) {
            filled.add(at(first + place));
        }
        filled.add(at(first));
        return filled.reversed();
    }

    /** A place that lies in no bay. */
    private int outermost() {
        int outermost = 0;
        for (int place = 1; place < loop.size(); place++) {
            outermost = loop.get(place).x() < loop.get(outermost).x() ? place : outermost;
        }
        return outermost;
    }

    private WallCorner at(int place) {
        return loop.get(place % loop.size());
    }

    /** Whether the loop runs inside the straight way between two of its places all along. */
    private boolean isBay(int from, int to, double across, double way) {
        WallCorner start = at(from);
        WallCorner end = at(to);
        for (int place = from + 1; place < to; place++) {
            WallCorner here = at(place);
            double inside = way * ((double) (end.x() - start.x()) * (here.z() - start.z()) - (double) (end.z() - start.z()) * (here.x() - start.x()));
            if (inside < -OUTSIDE * across) {
                return false;
            }
        }
        return across > 0;
    }

    private boolean isClear(WallCorner from, WallCorner to) {
        int steps = Math.max(Math.abs(to.x() - from.x()), Math.abs(to.z() - from.z()));
        for (int step = 1; step < steps; step++) {
            if (ground.bars((int) Math.round(from.x() + (double) (to.x() - from.x()) * step / steps), (int) Math.round(from.z() + (double) (to.z() - from.z()) * step / steps))) {
                return false;
            }
        }
        return true;
    }
}
