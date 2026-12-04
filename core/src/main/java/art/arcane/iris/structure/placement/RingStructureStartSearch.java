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

/**
 * Finds a start ring by ring around the locate origin, the way vanilla's placement-ring locate does: rings count
 * placement cells for random spread grids and chunks for density placements, and the search returns the nearest
 * start once any ring yields one. Concentric ring placements have finitely many starts and are all checked first.
 */
final class RingStructureStartSearch {
    private final StructureCandidateProbe probe;
    private final long seed;
    private LocatedStart best;

    RingStructureStartSearch(StructureCandidateProbe probe, long seed) {
        this.probe = probe;
        this.seed = seed;
    }

    StructureStart search(StructureSearchCatalog catalog, int maximumRing) {
        StructureCandidateChunks.forEachConcentricChunk(catalog.concentricRings(), seed, probe,
                (chunkX, chunkZ) -> best = LocatedStart.nearer(best, probe.probe(chunkX, chunkZ)));
        for (int ring = 0; ring <= maximumRing; ring++) {
            LocatedStart ringStart = nearestFirstStartOnRing(catalog, ring);
            best = LocatedStart.nearer(best, ringStart);
            if (ringStart != null) {
                break;
            }
        }
        return best == null ? null : best.start();
    }

    private LocatedStart nearestFirstStartOnRing(StructureSearchCatalog catalog, int ring) {
        LocatedStart nearest = null;
        for (StructureSearchCatalog.RandomSpreadGrid grid : catalog.randomSpread()) {
            nearest = LocatedStart.nearer(nearest, firstRandomSpreadStart(grid, ring));
        }
        if (catalog.hasDensity()) {
            nearest = LocatedStart.nearer(nearest, firstDensityStart(ring));
        }
        return nearest;
    }

    private LocatedStart firstRandomSpreadStart(StructureSearchCatalog.RandomSpreadGrid grid, int ring) {
        int centerCellX = Math.floorDiv(probe.centerChunkX(), grid.spacing());
        int centerCellZ = Math.floorDiv(probe.centerChunkZ(), grid.spacing());
        return StructureCandidateChunks.firstOnRing(centerCellX, centerCellZ, ring, (cellX, cellZ) -> {
            probe.claimCandidate();
            int[] chunk = grid.candidateChunk(cellX, cellZ, seed);
            return probe.probe(chunk[0], chunk[1]);
        });
    }

    private LocatedStart firstDensityStart(int ring) {
        return StructureCandidateChunks.firstOnRing(probe.centerChunkX(), probe.centerChunkZ(), ring,
                (chunkX, chunkZ) -> {
                    probe.claimCandidate();
                    return probe.probe(chunkX, chunkZ);
                });
    }
}
