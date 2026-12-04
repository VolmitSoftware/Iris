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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.pack.value.IrisRange;

/**
 * One carve call. Weights, surface heights, fluid boundaries and ceilings are per packed local column; the ranges
 * are world-relative for {@code worldYRange} and mantle-relative for {@code verticalRange}, which replaces the
 * profile's own range when present.
 */
record CaveCarveRequest(
        MantleWriter writer,
        int chunkX,
        int chunkZ,
        double[] columnWeights,
        double minWeight,
        double thresholdPenalty,
        IrisRange worldYRange,
        int[] surfaceHeights,
        long[] fluidBoundaries,
        int[] columnCeilings,
        IrisRange verticalRange,
        CaveFluidSupportPlan fluidSupportPlan
) {
}
