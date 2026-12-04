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

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The orders in which locate searches visit candidate cells and chunks. */
final class StructureCandidateChunks {
    private StructureCandidateChunks() {
    }

    /**
     * Probes the cells on the square ring at Chebyshev distance {@code ring} around the center, x-major and
     * ascending, and returns the first non-null result.
     */
    static <T> T firstOnRing(int centerX, int centerZ, int ring, CellProbe<T> probe) {
        for (int offsetX = -ring; offsetX <= ring; offsetX++) {
            boolean edgeX = offsetX == -ring || offsetX == ring;
            for (int offsetZ = -ring; offsetZ <= ring; offsetZ++) {
                boolean edgeZ = offsetZ == -ring || offsetZ == ring;
                if (!edgeX && !edgeZ) {
                    continue;
                }
                T result = probe.probe(centerX + offsetX, centerZ + offsetZ);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    static void forEachOnRing(int centerX, int centerZ, int ring, CellVisitor visitor) {
        firstOnRing(centerX, centerZ, ring, (x, z) -> {
            visitor.visit(x, z);
            return null;
        });
    }

    /**
     * Visits each distinct chunk of the concentric ring placements once, in placement and ring index order. Every
     * configured start claims a candidate, including starts that repeat an earlier chunk.
     */
    static void forEachConcentricChunk(List<IrisStructurePlacement> placements, long seed,
                                       StructureCandidateProbe probe, CellVisitor visitor) {
        Set<Long> visitedChunks = new LinkedHashSet<>();
        for (IrisStructurePlacement placement : placements) {
            int count = Math.max(1, placement.getRingCount());
            for (int placementIndex = 0; placementIndex < count; placementIndex++) {
                probe.claimCandidate();
                int[] chunk = StructurePlacementGrid.concentricRingChunk(placement, placementIndex, seed);
                if (chunk != null && visitedChunks.add(chunkKey(chunk[0], chunk[1]))) {
                    visitor.visit(chunk[0], chunk[1]);
                }
            }
        }
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    @FunctionalInterface
    interface CellProbe<T> {
        T probe(int x, int z);
    }

    @FunctionalInterface
    interface CellVisitor {
        void visit(int x, int z);
    }
}
