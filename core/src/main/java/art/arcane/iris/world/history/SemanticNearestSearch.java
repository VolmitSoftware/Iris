package art.arcane.iris.world.history;

import art.arcane.iris.world.history.GenerationSemanticIndex.ChunkReference;
import art.arcane.iris.world.history.GenerationSemanticIndex.Match;
import art.arcane.iris.world.history.GenerationSemanticIndex.Query;
import art.arcane.iris.world.history.GenerationSemanticIndex.RiverMatch;
import art.arcane.iris.world.history.GenerationSemanticIndex.RiverQuery;
import art.arcane.iris.world.history.GenerationSemanticIndex.SemanticKind;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * Finds the recorded chunk, structure or river feature nearest to an origin. Regions are visited nearest first and
 * skipped by their summaries; the search stops once the next region is farther away than the best match. Ties
 * break on coordinates and activation so the answer does not depend on visiting order.
 */
final class SemanticNearestSearch {
    private static final int BLOCKS_PER_CHUNK = 16;
    private static final long LAST_BLOCK_IN_CHUNK = BLOCKS_PER_CHUNK - 1L;
    private static final Comparator<ChunkCandidate> CHUNK_TIE_BREAK = Comparator
            .comparingInt(ChunkCandidate::chunkX)
            .thenComparingInt(ChunkCandidate::chunkZ)
            .thenComparingLong(ChunkCandidate::activationId);
    private static final Comparator<StructureCandidate> STRUCTURE_TIE_BREAK = Comparator
            .comparingInt((StructureCandidate candidate) -> candidate.occurrence().position().x())
            .thenComparingInt(candidate -> candidate.occurrence().position().z())
            .thenComparingInt(candidate -> candidate.occurrence().position().y())
            .thenComparingInt(StructureCandidate::chunkX)
            .thenComparingInt(StructureCandidate::chunkZ)
            .thenComparingLong(StructureCandidate::activationId);
    private static final Comparator<RiverMatch> RIVER_TIE_BREAK = Comparator
            .comparing(RiverMatch::occurrence, ChunkGenerationSemantics.riverFeatureComparator())
            .thenComparingInt(candidate -> candidate.chunk().chunkX())
            .thenComparingInt(candidate -> candidate.chunk().chunkZ())
            .thenComparingLong(candidate -> candidate.chunk().activationId());

    private final Regions regions;

    SemanticNearestSearch(Regions regions) {
        this.regions = regions;
    }

    /** The recorded regions a search reads, loaded under the caller's locks. */
    interface Regions {
        List<Long> regionKeys() throws IOException;

        SemanticRegionSummary summary(long regionKey) throws IOException;

        SemanticRegionShard region(long regionKey) throws IOException;
    }

    private record ChunkCandidate(int chunkX, int chunkZ, long activationId) {
    }

    private record StructureCandidate(
            int chunkX,
            int chunkZ,
            long activationId,
            ChunkGenerationSemantics.StructureOccurrence occurrence
    ) {
    }

    private record RegionCandidate(long regionKey, BigInteger chunkDistanceSquared, BigInteger blockDistanceSquared) {
    }

    private record ChunkOrigin(int chunkX, int chunkZ, int maxChunkRadius) {
        static ChunkOrigin of(ChunkGenerationSemantics.BlockPosition origin, int maxChunkRadius) {
            return new ChunkOrigin(
                    Math.floorDiv(origin.x(), BLOCKS_PER_CHUNK),
                    Math.floorDiv(origin.z(), BLOCKS_PER_CHUNK),
                    maxChunkRadius
            );
        }

        boolean reachesChunk(long chunkX, long chunkZ) {
            return Math.abs(chunkX - this.chunkX) <= maxChunkRadius && Math.abs(chunkZ - this.chunkZ) <= maxChunkRadius;
        }

        boolean reachesBlock(ChunkGenerationSemantics.BlockPosition position) {
            return reachesChunk(
                    Math.floorDiv(position.x(), BLOCKS_PER_CHUNK),
                    Math.floorDiv(position.z(), BLOCKS_PER_CHUNK)
            );
        }
    }

    /** The best candidate so far: nearest first, then the tie break. */
    private static final class Nearest<T> {
        private final Comparator<T> tieBreak;
        private T best;
        private BigInteger bestDistance;

        private Nearest(Comparator<T> tieBreak) {
            this.tieBreak = tieBreak;
        }

        void offer(T candidate, BigInteger distance) {
            if (best == null || isCloser(candidate, distance)) {
                best = candidate;
                bestDistance = distance;
            }
        }

        boolean isUnreachableFrom(BigInteger regionDistance) {
            return best != null && regionDistance.compareTo(bestDistance) > 0;
        }

        Optional<T> best() {
            return Optional.ofNullable(best);
        }

        private boolean isCloser(T candidate, BigInteger distance) {
            int distanceComparison = distance.compareTo(bestDistance);
            if (distanceComparison != 0) {
                return distanceComparison < 0;
            }
            return tieBreak.compare(candidate, best) < 0;
        }
    }

    Optional<Match> nearestChunk(Query query, Predicate<ChunkGenerationSemantics> eligibility) throws IOException {
        ChunkOrigin origin = ChunkOrigin.of(query.origin(), query.maxChunkRadius());
        Nearest<ChunkCandidate> nearest = new Nearest<>(CHUNK_TIE_BREAK);
        for (RegionCandidate candidateRegion : orderedCandidateRegions(query.origin(), query.maxChunkRadius(), false)) {
            if (nearest.isUnreachableFrom(candidateRegion.chunkDistanceSquared())) {
                break;
            }
            SemanticRegionSummary summary = regions.summary(candidateRegion.regionKey());
            if (!summary.keys(query.kind()).contains(query.key())
                    || !summary.mayContainActivation(query.activationFilter())) {
                continue;
            }
            for (ChunkGenerationSemantics semantics : regions.region(candidateRegion.regionKey()).records()) {
                offerChunk(query, eligibility, origin, semantics, nearest);
            }
        }
        return nearest.best().map(best -> new Match(
                query.kind(),
                query.key(),
                new ChunkReference(best.chunkX(), best.chunkZ(), best.activationId()),
                Optional.empty()
        ));
    }

    Optional<Match> nearestStructure(Query query, Predicate<ChunkGenerationSemantics> eligibility) throws IOException {
        ChunkOrigin origin = ChunkOrigin.of(query.origin(), query.maxChunkRadius());
        Nearest<StructureCandidate> nearest = new Nearest<>(STRUCTURE_TIE_BREAK);
        for (RegionCandidate candidateRegion : orderedCandidateRegions(query.origin(), query.maxChunkRadius(), true)) {
            if (nearest.isUnreachableFrom(candidateRegion.blockDistanceSquared())) {
                break;
            }
            SemanticRegionSummary summary = regions.summary(candidateRegion.regionKey());
            if (!summary.keys(SemanticKind.STRUCTURE).contains(query.key())
                    || !summary.mayContainActivation(query.activationFilter())) {
                continue;
            }
            for (ChunkGenerationSemantics semantics : regions.region(candidateRegion.regionKey()).records()) {
                if (eligibility.test(semantics) && matchesActivation(semantics.activationId(), query.activationFilter())) {
                    offerStructures(query, origin, semantics, nearest);
                }
            }
        }
        return nearest.best().map(best -> new Match(
                SemanticKind.STRUCTURE,
                query.key(),
                new ChunkReference(best.chunkX(), best.chunkZ(), best.activationId()),
                Optional.of(best.occurrence().position())
        ));
    }

    Optional<RiverMatch> nearestRiver(RiverQuery query, Predicate<ChunkGenerationSemantics> eligibility) throws IOException {
        ChunkOrigin origin = ChunkOrigin.of(query.origin(), query.maxChunkRadius());
        Nearest<RiverMatch> nearest = new Nearest<>(RIVER_TIE_BREAK);
        for (RegionCandidate candidateRegion : orderedCandidateRegions(query.origin(), query.maxChunkRadius(), true)) {
            if (nearest.isUnreachableFrom(candidateRegion.blockDistanceSquared())) {
                break;
            }
            SemanticRegionSummary summary = regions.summary(candidateRegion.regionKey());
            if (!summary.hasAnyRiverType(query.types())
                    || !summary.mayContainActivation(query.activationFilter())) {
                continue;
            }
            for (ChunkGenerationSemantics semantics : regions.region(candidateRegion.regionKey()).records()) {
                if (eligibility.test(semantics) && matchesActivation(semantics.activationId(), query.activationFilter())) {
                    offerRiverFeatures(query, origin, semantics, nearest);
                }
            }
        }
        return nearest.best();
    }

    private static void offerChunk(
            Query query,
            Predicate<ChunkGenerationSemantics> eligibility,
            ChunkOrigin origin,
            ChunkGenerationSemantics semantics,
            Nearest<ChunkCandidate> nearest
    ) {
        if (!matchesActivation(semantics.activationId(), query.activationFilter())
                || !eligibility.test(semantics)
                || !keys(semantics, query.kind()).contains(query.key())) {
            return;
        }
        if (!origin.reachesChunk(semantics.chunkX(), semantics.chunkZ())) {
            return;
        }
        long deltaX = (long) semantics.chunkX() - origin.chunkX();
        long deltaZ = (long) semantics.chunkZ() - origin.chunkZ();
        nearest.offer(
                new ChunkCandidate(semantics.chunkX(), semantics.chunkZ(), semantics.activationId()),
                squared(deltaX).add(squared(deltaZ))
        );
    }

    private static void offerStructures(
            Query query,
            ChunkOrigin origin,
            ChunkGenerationSemantics semantics,
            Nearest<StructureCandidate> nearest
    ) {
        for (ChunkGenerationSemantics.StructureOccurrence occurrence : semantics.structures()) {
            if (!query.key().equals(occurrence.key()) || !origin.reachesBlock(occurrence.position())) {
                continue;
            }
            nearest.offer(
                    new StructureCandidate(semantics.chunkX(), semantics.chunkZ(), semantics.activationId(), occurrence),
                    horizontalDistanceSquared(query.origin(), occurrence.position())
            );
        }
    }

    private static void offerRiverFeatures(
            RiverQuery query,
            ChunkOrigin origin,
            ChunkGenerationSemantics semantics,
            Nearest<RiverMatch> nearest
    ) {
        for (ChunkGenerationSemantics.RiverFeatureOccurrence occurrence : semantics.riverFeatures()) {
            if (!query.types().contains(occurrence.type()) || !origin.reachesBlock(occurrence.position())) {
                continue;
            }
            nearest.offer(
                    new RiverMatch(
                            occurrence,
                            new ChunkReference(semantics.chunkX(), semantics.chunkZ(), semantics.activationId())
                    ),
                    horizontalDistanceSquared(query.origin(), occurrence.position())
            );
        }
    }

    private List<RegionCandidate> orderedCandidateRegions(
            ChunkGenerationSemantics.BlockPosition origin,
            int maximumChunkRadius,
            boolean orderByBlockDistance
    ) throws IOException {
        List<Long> regionKeys = regions.regionKeys();
        int originChunkX = Math.floorDiv(origin.x(), BLOCKS_PER_CHUNK);
        int originChunkZ = Math.floorDiv(origin.z(), BLOCKS_PER_CHUNK);
        long minimumChunkX = (long) originChunkX - maximumChunkRadius;
        long maximumChunkX = (long) originChunkX + maximumChunkRadius;
        long minimumChunkZ = (long) originChunkZ - maximumChunkRadius;
        long maximumChunkZ = (long) originChunkZ + maximumChunkRadius;
        ArrayList<RegionCandidate> candidates = new ArrayList<>(regionKeys.size());
        for (long regionKey : regionKeys) {
            long regionMinimumChunkX = (long) RegionChunkGrid.regionX(regionKey) * RegionChunkGrid.CHUNKS_PER_SIDE;
            long regionMaximumChunkX = regionMinimumChunkX + RegionChunkGrid.CHUNKS_PER_SIDE - 1L;
            long regionMinimumChunkZ = (long) RegionChunkGrid.regionZ(regionKey) * RegionChunkGrid.CHUNKS_PER_SIDE;
            long regionMaximumChunkZ = regionMinimumChunkZ + RegionChunkGrid.CHUNKS_PER_SIDE - 1L;
            if (regionMaximumChunkX < minimumChunkX || regionMinimumChunkX > maximumChunkX
                    || regionMaximumChunkZ < minimumChunkZ || regionMinimumChunkZ > maximumChunkZ) {
                continue;
            }
            candidates.add(new RegionCandidate(
                    regionKey,
                    distanceSquaredToRegion(
                            originChunkX,
                            originChunkZ,
                            regionMinimumChunkX,
                            regionMaximumChunkX,
                            regionMinimumChunkZ,
                            regionMaximumChunkZ
                    ),
                    distanceSquaredToRegion(
                            origin.x(),
                            origin.z(),
                            regionMinimumChunkX * BLOCKS_PER_CHUNK,
                            regionMaximumChunkX * BLOCKS_PER_CHUNK + LAST_BLOCK_IN_CHUNK,
                            regionMinimumChunkZ * BLOCKS_PER_CHUNK,
                            regionMaximumChunkZ * BLOCKS_PER_CHUNK + LAST_BLOCK_IN_CHUNK
                    )
            ));
        }
        Comparator<RegionCandidate> distanceComparator = orderByBlockDistance
                ? Comparator.comparing(RegionCandidate::blockDistanceSquared)
                : Comparator.comparing(RegionCandidate::chunkDistanceSquared);
        candidates.sort(distanceComparator
                .thenComparingInt(candidate -> RegionChunkGrid.regionX(candidate.regionKey()))
                .thenComparingInt(candidate -> RegionChunkGrid.regionZ(candidate.regionKey())));
        return candidates;
    }

    private static Set<String> keys(ChunkGenerationSemantics semantics, SemanticKind kind) {
        return switch (kind) {
            case SURFACE_BIOME -> semantics.surfaceBiomeKeys();
            case CAVE_BIOME -> semantics.caveBiomeKeys();
            case REGION -> semantics.regionKeys();
            case RIVER_PROFILE -> semantics.riverProfileKeys();
            case OBJECT -> semantics.objectKeys();
            case STRUCTURE -> throw new IllegalArgumentException("Structure keys require exact positions");
        };
    }

    private static BigInteger distanceSquaredToRegion(
            long originX,
            long originZ,
            long minimumX,
            long maximumX,
            long minimumZ,
            long maximumZ
    ) {
        long distanceX = distanceToRange(originX, minimumX, maximumX);
        long distanceZ = distanceToRange(originZ, minimumZ, maximumZ);
        return squared(distanceX).add(squared(distanceZ));
    }

    private static long distanceToRange(long value, long minimum, long maximum) {
        if (value < minimum) {
            return minimum - value;
        }
        return value > maximum ? value - maximum : 0L;
    }

    private static BigInteger squared(long value) {
        BigInteger integer = BigInteger.valueOf(value);
        return integer.multiply(integer);
    }

    private static BigInteger horizontalDistanceSquared(
            ChunkGenerationSemantics.BlockPosition first,
            ChunkGenerationSemantics.BlockPosition second
    ) {
        BigInteger deltaX = BigInteger.valueOf((long) first.x() - second.x());
        BigInteger deltaZ = BigInteger.valueOf((long) first.z() - second.z());
        return deltaX.multiply(deltaX).add(deltaZ.multiply(deltaZ));
    }

    private static boolean matchesActivation(long activationId, OptionalLong activationFilter) {
        return activationFilter.isEmpty() || activationFilter.getAsLong() == activationId;
    }
}
