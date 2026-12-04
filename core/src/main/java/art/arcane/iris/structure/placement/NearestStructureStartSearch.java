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
 * Finds the start nearest to the locate origin within a square chunk radius. Random spread grids and density
 * placements are scanned in rings outward from the origin, and each scan stops at the first ring that cannot
 * beat the best start found so far; concentric ring placements have finitely many starts and are all checked.
 */
final class NearestStructureStartSearch {
    private final StructureCandidateProbe probe;
    private final long seed;
    private final int radiusChunks;
    private LocatedStart best;

    NearestStructureStartSearch(StructureCandidateProbe probe, long seed, int radiusChunks) {
        this.probe = probe;
        this.seed = seed;
        this.radiusChunks = radiusChunks;
    }

    StructureStart search(StructureSearchCatalog catalog) {
        for (StructureSearchCatalog.RandomSpreadGrid grid : catalog.randomSpread()) {
            searchRandomSpread(grid);
        }
        StructureCandidateChunks.forEachConcentricChunk(
                catalog.concentricRings(), seed, probe, this::offerWithinRadius);
        if (catalog.hasDensity()) {
            searchDensity();
        }
        return best == null ? null : best.start();
    }

    private void searchRandomSpread(StructureSearchCatalog.RandomSpreadGrid grid) {
        int spacing = grid.spacing();
        int centerChunkX = probe.centerChunkX();
        int centerChunkZ = probe.centerChunkZ();
        int centerCellX = Math.floorDiv(centerChunkX, spacing);
        int centerCellZ = Math.floorDiv(centerChunkZ, spacing);
        int cellRadius = (radiusChunks / spacing) + 2;
        for (int ring = 0; ring <= cellRadius; ring++) {
            long ringChunkDistance = StructureLocateDistance.cellRingDistanceLowerBound(
                    ring, spacing, centerChunkX, centerChunkZ, centerCellX, centerCellZ);
            if (cannotBeat(StructureLocateDistance.chunkDeltaBlockDistanceSquaredLowerBound(ringChunkDistance))) {
                return;
            }
            StructureCandidateChunks.forEachOnRing(centerCellX, centerCellZ, ring, (cellX, cellZ) -> {
                probe.claimCandidate();
                int[] chunk = grid.candidateChunk(cellX, cellZ, seed);
                offerWithinRadius(chunk[0], chunk[1]);
            });
        }
    }

    private void searchDensity() {
        for (int ring = 0; ring <= radiusChunks; ring++) {
            if (cannotBeat(StructureLocateDistance.chunkDeltaBlockDistanceSquaredLowerBound(ring))) {
                return;
            }
            StructureCandidateChunks.forEachOnRing(
                    probe.centerChunkX(), probe.centerChunkZ(), ring, this::offerDensityChunk);
        }
    }

    private void offerWithinRadius(int chunkX, int chunkZ) {
        if (!StructureLocateDistance.withinRadius(
                chunkX, chunkZ, probe.centerChunkX(), probe.centerChunkZ(), radiusChunks)
                || cannotBeat(probe.chunkDistanceSquaredLowerBound(chunkX, chunkZ))) {
            return;
        }
        best = LocatedStart.nearer(best, probe.probe(chunkX, chunkZ));
    }

    private void offerDensityChunk(int chunkX, int chunkZ) {
        if (cannotBeat(probe.chunkDistanceSquaredLowerBound(chunkX, chunkZ))) {
            return;
        }
        probe.claimCandidate();
        best = LocatedStart.nearer(best, probe.probe(chunkX, chunkZ));
    }

    private boolean cannotBeat(long distanceSquaredLowerBound) {
        return best != null && distanceSquaredLowerBound >= best.distanceSquared();
    }
}
