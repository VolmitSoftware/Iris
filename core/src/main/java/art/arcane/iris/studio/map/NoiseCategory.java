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

import art.arcane.iris.generation.noise.NoiseStyle;

import java.util.List;

/** The groups the noise explorer lists its sources under, in list order. */
enum NoiseCategory {
    CUSTOM("Custom"),
    PACK_GENERATORS("Pack Generators"),
    PACK_PALETTES("Pack Palettes"),
    SIMPLEX("Simplex"),
    PERLIN("Perlin"),
    CELLULAR("Cellular"),
    IRIS("Iris"),
    CLOVER("Clover"),
    HEXAGON("Hexagon"),
    VASCULAR("Vascular"),
    GLOBE("Globe"),
    CUBIC("Cubic"),
    FRACTAL("Fractal"),
    STATIC("Static"),
    NOWHERE("Nowhere"),
    SIERPINSKI("Sierpinski"),
    UTILITY("Utility"),
    OTHER("Other");

    private static final String FLAT_STYLE = "FLAT";
    private static final String FRACTAL_PREFIX = "FRACTAL";
    private static final List<StylePrefix> STYLE_PREFIXES = List.of(
            new StylePrefix("STATIC", STATIC),
            new StylePrefix("IRIS", IRIS),
            new StylePrefix("CLOVER", CLOVER),
            new StylePrefix("VASCULAR", VASCULAR),
            new StylePrefix("CELLULAR", CELLULAR),
            new StylePrefix("HEX", HEXAGON),
            new StylePrefix("SIERPINSKI", SIERPINSKI),
            new StylePrefix("NOWHERE", NOWHERE),
            new StylePrefix("GLOB", GLOBE),
            new StylePrefix("PERLIN", PERLIN),
            new StylePrefix("CUBIC", CUBIC)
    );

    private final String label;

    NoiseCategory(String label) {
        this.label = label;
    }

    static NoiseCategory of(NoiseStyle style) {
        String name = style.name();
        if (name.equals(FLAT_STYLE)) {
            return UTILITY;
        }
        for (StylePrefix prefix : STYLE_PREFIXES) {
            if (name.startsWith(prefix.prefix())) {
                return prefix.category();
            }
        }
        if (name.startsWith(FRACTAL_PREFIX)) {
            return name.contains(CUBIC.name()) ? CUBIC : FRACTAL;
        }
        return name.contains(SIMPLEX.name()) ? SIMPLEX : OTHER;
    }

    String label() {
        return label;
    }

    boolean isFromPack() {
        return this == PACK_GENERATORS || this == PACK_PALETTES;
    }

    private record StylePrefix(String prefix, NoiseCategory category) {
    }
}
