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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.memory.CacheMeter;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** The browser has one thread and no memory budget, so a map that starts over when it is full is enough. */
final class CaveDensityGrid {
    static final int LATTICE_SHIFT = 3;
    private static final int MOST_COLUMNS = 1024;

    private final Map<Object, Owner> owners = new HashMap<>();
    private final Map<Place, Column> columns = new HashMap<>();
    private final CacheMeter meter = new CacheMeter();

    CaveDensityGrid(int height) {
    }

    Owner owner(Object fieldKey) {
        return owners.computeIfAbsent(fieldKey, (Object key) -> new Owner());
    }

    CacheMeter densityMeter() {
        return meter;
    }

    Column column(Owner owner, int height, int latticeX, int latticeZ) {
        if (columns.size() >= MOST_COLUMNS) {
            columns.clear();
        }
        return columns.computeIfAbsent(new Place(owner, latticeX, latticeZ), (Place place) -> new Column(place, height));
    }

    static final class Owner {
    }

    private record Place(Owner owner, int x, int z) {
    }

    static final class Column {
        private final Place place;
        private final double[] values;

        private Column(Place place, int height) {
            this.place = place;
            values = new double[height];
            Arrays.fill(values, Double.NaN);
        }

        boolean matches(Owner owner, int latticeX, int latticeZ) {
            return place.owner == owner && place.x == latticeX && place.z == latticeZ;
        }

        double get(int y) {
            return y < values.length ? values[y] : Double.NaN;
        }

        void set(int y, double value) {
            if (y < values.length) {
                values[y] = value;
            }
        }
    }
}
