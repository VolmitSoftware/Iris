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

import art.arcane.volmlib.nativelib.terrain.StructureLocateLimitException;

import java.util.Objects;

/**
 * One locate request's view of candidate chunks: it counts each candidate against a fixed safety budget, resolves
 * the structure start in a chunk, applies the caller's filter, and measures the start from the request origin.
 */
final class StructureCandidateProbe {
    private static final int CANDIDATE_BUDGET = 4_096;

    private final StartResolver resolver;
    private final IrisStructureLocator.CandidateFilter filter;
    private final int fromBlockX;
    private final int fromBlockZ;
    private int claimedCandidates;

    StructureCandidateProbe(StartResolver resolver, IrisStructureLocator.CandidateFilter filter,
                            int fromBlockX, int fromBlockZ) {
        this.resolver = resolver;
        this.filter = Objects.requireNonNull(filter, "Structure locate filter must not be null");
        this.fromBlockX = fromBlockX;
        this.fromBlockZ = fromBlockZ;
    }

    int centerChunkX() {
        return fromBlockX >> 4;
    }

    int centerChunkZ() {
        return fromBlockZ >> 4;
    }

    /** Counts one more candidate, failing the search with a limit once the budget is spent. */
    void claimCandidate() {
        if (claimedCandidates >= CANDIDATE_BUDGET) {
            throw new StructureLocateLimitException();
        }
        claimedCandidates++;
    }

    /** The start in the chunk when one resolves and the filter accepts the chunk, otherwise null. */
    LocatedStart probe(int chunkX, int chunkZ) {
        StructureStart start = resolver.startIn(chunkX, chunkZ);
        if (start == null || !filter.accept(chunkX, chunkZ)) {
            return null;
        }
        return new LocatedStart(start, StructureLocateDistance.blockDistanceSquared(start, fromBlockX, fromBlockZ));
    }

    long chunkDistanceSquaredLowerBound(int chunkX, int chunkZ) {
        return StructureLocateDistance.chunkBlockDistanceSquaredLowerBound(chunkX, chunkZ, fromBlockX, fromBlockZ);
    }

    /** Resolves where the searched structure starts in a chunk, or null when it does not start there. */
    @FunctionalInterface
    interface StartResolver {
        StructureStart startIn(int chunkX, int chunkZ);
    }
}
