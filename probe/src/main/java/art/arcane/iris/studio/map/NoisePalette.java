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

package art.arcane.iris.studio.map;

enum NoisePalette {
    TERRAIN("Terrain", 0D, 1D, new int[]{0x071A2F, 0x155E75, 0x2A9D8F, 0xE9C46A, 0xF4F1DE}),
    SIGNED("Signed", -1D, 1D, new int[]{0x173B66, 0x4F86C6, 0xE7EDF3, 0xE89555, 0x9D3B35}),
    GRAYSCALE("Grayscale", 0D, 1D, new int[]{0x050505, 0xFFFFFF});

    static final int INVALID_COLOR = 0xFF2DAA;

    private final String label;
    private final double minimum;
    private final double maximum;
    private final int[] stops;

    NoisePalette(String label, double minimum, double maximum, int[] stops) {
        this.label = label;
        this.minimum = minimum;
        this.maximum = maximum;
        this.stops = stops;
    }

    int[] stops() {
        return stops.clone();
    }

    String label() {
        return label;
    }

    double minimum() {
        return minimum;
    }

    double maximum() {
        return maximum;
    }
}
