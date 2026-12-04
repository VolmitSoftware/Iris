package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.IrisStructureLocator;

import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationSemanticIndex;
import art.arcane.volmlib.util.math.Position2;

import java.util.Objects;
import java.util.Optional;

final class HistoryAwareLocator<T> implements Locator<T> {
    private final GenerationSemanticIndex.SemanticKind kind;
    private final String key;
    private final Locator<T> active;

    HistoryAwareLocator(
            GenerationSemanticIndex.SemanticKind kind,
            String key,
            Locator<T> active
    ) {
        this.kind = Objects.requireNonNull(kind, "kind");
        String requiredKey = Objects.requireNonNull(key, "key");
        if (requiredKey.isBlank()) {
            throw new IllegalArgumentException("Locator key cannot be blank.");
        }
        this.key = requiredKey;
        this.active = Objects.requireNonNull(active, "active locator");
    }

    @Override
    public boolean matches(Engine engine, Position2 chunk) {
        Optional<ChunkGenerationSemantics> recorded = GenerationLocatorPolicy.recorded(engine, chunk);
        if (recorded.isPresent()) {
            return contains(recorded.get());
        }
        if (!GenerationLocatorPolicy.allowsProceduralPrediction(engine, chunk)) {
            return false;
        }
        return GenerationLocatorPolicy.evaluateScoped(
                engine,
                chunk,
                () -> active.matches(engine, chunk)
        );
    }

    @Override
    public boolean matchesForSearch(Engine engine, Position2 chunk) {
        if (GenerationLocatorPolicy.recorded(engine, chunk).isPresent()
                || !GenerationLocatorPolicy.allowsProceduralPrediction(engine, chunk)) {
            return false;
        }
        return GenerationLocatorPolicy.evaluateScoped(
                engine,
                chunk,
                () -> active.matches(engine, chunk)
        );
    }

    @Override
    public SearchCandidate nearestRecordedCandidate(Engine engine, Position2 origin, int maxChunkRadius) {
        GenerationHistory history = GenerationLocatorPolicy.history(engine).orElse(null);
        if (history == null) {
            return null;
        }
        GenerationSemanticIndex.Match match = history.findRecorded(
                GenerationSemanticIndex.Query.acrossActivations(
                        kind,
                        key,
                        new ChunkGenerationSemantics.BlockPosition(
                                blockCenter(origin.getX()),
                                0,
                                blockCenter(origin.getZ())
                        ),
                        maxChunkRadius
                )
        ).orElse(null);
        if (match == null) {
            return null;
        }
        ChunkGenerationSemantics.BlockPosition exactPosition = match.exactPosition().orElse(null);
        if (exactPosition != null) {
            return new SearchCandidate(
                    new Position2(match.chunk().chunkX(), match.chunk().chunkZ()),
                    exactPosition.x(),
                    exactPosition.z()
            );
        }
        return SearchCandidate.atChunkCenter(
                new Position2(match.chunk().chunkX(), match.chunk().chunkZ())
        );
    }

    @Override
    public SearchCandidate candidateForMatchedChunk(Engine engine, Position2 chunk) {
        if (kind != GenerationSemanticIndex.SemanticKind.STRUCTURE) {
            return SearchCandidate.atChunkCenter(chunk);
        }
        IrisStructureLocator.LocateResult result = GenerationLocatorPolicy.evaluateValueScoped(
                engine,
                chunk,
                () -> IrisStructureLocator.locateInChunk(engine, key, chunk.getX(), chunk.getZ())
        );
        if (!result.found()) {
            return null;
        }
        return new SearchCandidate(chunk, result.originX(), result.originZ());
    }

    private boolean contains(ChunkGenerationSemantics semantics) {
        return switch (kind) {
            case SURFACE_BIOME -> semantics.surfaceBiomeKeys().contains(key);
            case CAVE_BIOME -> semantics.caveBiomeKeys().contains(key);
            case REGION -> semantics.regionKeys().contains(key);
            case RIVER_PROFILE -> semantics.riverProfileKeys().contains(key);
            case OBJECT -> semantics.objectKeys().contains(key);
            case STRUCTURE -> semantics.structures().stream()
                    .anyMatch(occurrence -> occurrence.key().equals(key));
        };
    }

    private static int blockCenter(int chunkCoordinate) {
        long center = (long) chunkCoordinate * 16L + 8L;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, center));
    }
}
