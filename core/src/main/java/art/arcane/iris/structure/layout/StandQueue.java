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

import art.arcane.iris.structure.layout.CompoundYard.Stand;
import art.arcane.iris.structure.layout.CompoundYard.Taste;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntHeapPriorityQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.stream.IntStream;

/** The places an object could stand at, from the best to the worst, and of two as good the one added first. A cost is only worked out once the place may be the next. */
final class StandQueue {
    private final Taste taste;
    private final List<Stand> turned = new ArrayList<>();
    private final LongArrayList places = new LongArrayList();
    /** Which one of {@link #turned} stands at every place. */
    private final IntArrayList turns = new IntArrayList();
    /** What every place costs, or at least costs until it is {@link #known}. */
    private final DoubleArrayList costs = new DoubleArrayList();
    private final BitSet known = new BitSet();
    private IntHeapPriorityQueue best;
    private Taste.Least least;

    StandQueue(Taste taste) {
        this.taste = taste;
    }

    /** Takes the places added from here on as ways to move this stand. */
    void turn(Stand stand) {
        turned.add(stand);
        least = taste.least(stand);
    }

    void add(int x, int z) {
        double cost = least.at(x, z);
        if (cost < Double.MAX_VALUE) {
            places.add(GroundWorks.key(x, z));
            turns.add(turned.size() - 1);
            costs.add(cost);
        }
    }

    /** Null when none is left. Nothing can be added once the first one is taken. */
    Stand next() {
        if (best == null) {
            best = new IntHeapPriorityQueue(IntStream.range(0, places.size()).toArray(), places.size(), this::compared);
        }
        while (!best.isEmpty()) {
            int index = best.dequeueInt();
            Stand stand = turned.get(turns.getInt(index)).moved(GroundWorks.x(places.getLong(index)), GroundWorks.z(places.getLong(index)));
            if (known.get(index)) {
                return stand;
            }
            double cost = taste.cost(stand);
            if (cost < Double.MAX_VALUE) {
                known.set(index);
                costs.set(index, cost);
                best.enqueue(index);
            }
        }
        return null;
    }

    /** A place whose cost is not known yet goes before one that costs as much, since it may turn out as good and have been added first. */
    private int compared(int index, int other) {
        int order = Double.compare(costs.getDouble(index), costs.getDouble(other));
        order = order != 0 ? order : Boolean.compare(known.get(index), known.get(other));
        return order != 0 ? order : Integer.compare(index, other);
    }
}
