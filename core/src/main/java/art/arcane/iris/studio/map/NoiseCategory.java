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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.noise.NoiseStyle;

/**
 * The groups of the noise source list, and the group each built-in style belongs to.
 */
public enum NoiseCategory {
    CUSTOM("Custom"),
    PACK_GENERATORS("Pack Generators"),
    PACK_PALETTES("Pack Palettes"),
    SMOOTH("Smooth"),
    RIDGED("Ridged"),
    CELLS("Cells"),
    HEXAGONS("Hexagons"),
    PATTERNS("Patterns"),
    LAND("Land shapes"),
    UTILITY("Utility");

    private final String label;

    NoiseCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    boolean isFromPack() {
        return this == PACK_GENERATORS || this == PACK_PALETTES;
    }

    public static NoiseCategory of(NoiseStyle style) {
        return switch (style) {
            case FLAT, STATIC -> UTILITY;
            case SIMPLEX, CLOUDS, CLOVER, IRIS, NOWHERE, FRACTAL_WATER, FRACTAL_SMOKE, SIMPLEX_VASCULAR, SIMPLEX_CELLS -> SMOOTH;
            case FRACTAL_BILLOW_SIMPLEX, BILLOWS, FRACTAL_BILLOW_IRIS, FRACTAL_RM_SIMPLEX, NOWHERE_SUPERFRACTAL -> RIDGED;
            case CELLULAR, CELLULAR_IRIS, NOWHERE_CELLULAR, CELLULAR_HEIGHT, CELLULAR_HEIGHT_IRIS, VASCULAR, VASCULAR_IRIS,
                 NOWHERE_VASCULAR, SHARDS, GLOB -> CELLS;
            case HEXAGON, HEX_RANDOM_SIZE, HEX_JAMES -> HEXAGONS;
            case SIERPINSKI_TRIANGLE, GYROID, QUASICRYSTAL, TRUCHET, CRATER, VORTEX, DUNE, STRATA, WOOD, GABOR, MARBLE, SCALES,
                 CHLADNI, KALEIDOSCOPE, MENGER_SPONGE, CIRCUIT -> PATTERNS;
            case PLATEAU, TERRACE, LEDGES, FAULTS, COLUMNS, BASIN, SINKHOLES, RAVINE, BRAIDED, POLYGONS, KARST, MOUNDS, DRUMLINS,
                 CUESTA, PLATES, RANGES, ALPINE, ERODED, ATOLLS, SASTRUGI, PATCHES, VEINS -> LAND;
        };
    }
}
