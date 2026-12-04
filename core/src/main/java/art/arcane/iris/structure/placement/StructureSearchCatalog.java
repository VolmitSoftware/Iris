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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.runtime.Engine;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The searchable placements of one structure key, grouped by how a search enumerates their candidate chunks:
 * random spread grids (deduplicated), concentric ring placements, and whether any density placement exists.
 */
record StructureSearchCatalog(List<RandomSpreadGrid> randomSpread,
                              List<IrisStructurePlacement> concentricRings,
                              boolean hasDensity) {

    static StructureSearchCatalog of(Engine engine, String key) {
        Set<RandomSpreadGrid> randomSpread = new LinkedHashSet<>();
        List<IrisStructurePlacement> concentricRings = new ArrayList<>();
        boolean hasDensity = false;
        for (IrisStructurePlacement placement : StructurePlacementIndex.of(engine).placements()) {
            if (!isSearchable(engine, placement) || !StructureKeys.matches(placement, key, engine.getData())) {
                continue;
            }
            switch (placement.getDistribution()) {
                case RANDOM_SPREAD -> randomSpread.add(RandomSpreadGrid.of(placement));
                case CONCENTRIC_RINGS -> concentricRings.add(placement);
                case DENSITY -> hasDensity = true;
            }
        }
        return new StructureSearchCatalog(List.copyOf(randomSpread), List.copyOf(concentricRings), hasDensity);
    }

    boolean isEmpty() {
        return randomSpread.isEmpty() && concentricRings.isEmpty() && !hasDensity;
    }

    static boolean isSearchableDensity(Engine engine, IrisStructurePlacement placement) {
        return placement != null
                && placement.getDistribution() == StructureDistribution.DENSITY
                && isSearchable(engine, placement);
    }

    /** Whether the placement can start anywhere: a positive density and a height band that overlaps the world. */
    static boolean isSearchable(Engine engine, IrisStructurePlacement placement) {
        if (engine == null || placement == null || placement.getDistribution() == null
                || engine.getHeight() <= 0) {
            return false;
        }
        if (placement.getDistribution() == StructureDistribution.DENSITY
                && !(placement.getDensity() > 0.0)) {
            return false;
        }
        long worldMin = (long) engine.getMinHeight() + (placement.isAnchoredUnderground() ? 1L : 0L);
        long worldMax = (long) engine.getMinHeight() + engine.getHeight()
                - (placement.resolvedAnchor().isCave() ? 2L : 1L);
        if (worldMin > worldMax) {
            return false;
        }
        long configuredMin = placement.isAnchoredUnderground()
                ? Math.min(placement.getMinHeight(), placement.getMaxHeight())
                : placement.getMinHeight();
        long configuredMax = placement.isAnchoredUnderground()
                ? Math.max(placement.getMinHeight(), placement.getMaxHeight())
                : placement.getMaxHeight();
        return configuredMin <= configuredMax && configuredMin <= worldMax && configuredMax >= worldMin;
    }

    /** A random spread grid: one candidate chunk per spacing-sized cell, at a seeded offset within the cell. */
    record RandomSpreadGrid(int spacing, int separation, int salt) {
        static RandomSpreadGrid of(IrisStructurePlacement placement) {
            return new RandomSpreadGrid(Math.max(1, placement.getSpacing()), placement.getSeparation(),
                    StructurePlacementGrid.placementSalt(placement));
        }

        int[] candidateChunk(int cellX, int cellZ, long seed) {
            return StructurePlacementGrid.randomSpreadCellChunk(cellX, cellZ, spacing, separation, salt, seed);
        }
    }
}
