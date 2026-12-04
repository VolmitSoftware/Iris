package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.volmlib.util.math.Position2;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class GenerationLocatorPolicy {
    private GenerationLocatorPolicy() {
    }

    static Optional<GenerationHistory> history(Engine engine) {
        if (!(engine instanceof IrisEngine irisEngine)) {
            return Optional.empty();
        }
        return irisEngine.getGenerationHistoryRuntimeRouter()
                .map(GenerationHistoryRuntimeRouter::history);
    }

    static Optional<ChunkGenerationSemantics> recorded(Engine engine, Position2 chunk) {
        GenerationHistory history = history(engine).orElse(null);
        if (history == null) {
            return Optional.empty();
        }
        return history.semantics(chunk.getX(), chunk.getZ())
                .filter(ChunkGenerationSemantics::sealed);
    }

    static boolean allowsActivePrediction(Engine engine, Position2 chunk) {
        if (!engine.getComplex().allowsNewGenerationChunk(chunk.getX(), chunk.getZ())) {
            return false;
        }
        GenerationHistory history = history(engine).orElse(null);
        if (history == null) {
            return true;
        }
        return history.isActiveUnowned(chunk.getX(), chunk.getZ())
                && recorded(engine, chunk).isEmpty();
    }

    static boolean allowsHistoricalFallback(Engine engine, Position2 chunk) {
        GenerationHistory history = history(engine).orElse(null);
        return history != null
                && history.isHistoricallyOwned(chunk.getX(), chunk.getZ())
                && recorded(engine, chunk).isEmpty();
    }

    static boolean allowsProceduralPrediction(Engine engine, Position2 chunk) {
        return allowsHistoricalFallback(engine, chunk) || allowsActivePrediction(engine, chunk);
    }

    static boolean hasHistoricalFallbackInSquare(
            Engine engine,
            Position2 center,
            int radius
    ) {
        if (radius < 0) {
            throw new IllegalArgumentException("Historical fallback radius cannot be negative.");
        }
        GenerationHistory history = history(engine).orElse(null);
        return history != null && history.hasHistoricalFallbackInSquare(center.getX(), center.getZ(), radius);
    }

    static boolean evaluateScoped(
            Engine engine,
            Position2 chunk,
            BooleanSupplier query
    ) {
        BooleanSupplier requiredQuery = Objects.requireNonNull(query, "query");
        if (!(engine instanceof IrisEngine irisEngine)) {
            return requiredQuery.getAsBoolean();
        }
        int blockX = Math.multiplyExact(chunk.getX(), 16);
        int blockZ = Math.multiplyExact(chunk.getZ(), 16);
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     irisEngine.openGenerationHistoryCoordinateScope(blockX, blockZ)) {
            return requiredQuery.getAsBoolean();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to scope an Iris locator query at chunk "
                    + chunk.getX() + "," + chunk.getZ() + ".", exception);
        }
    }

    static <T> T evaluateValueScoped(
            Engine engine,
            Position2 chunk,
            Supplier<T> query
    ) {
        Supplier<T> requiredQuery = Objects.requireNonNull(query, "query");
        if (!(engine instanceof IrisEngine irisEngine)) {
            return requiredQuery.get();
        }
        int blockX = Math.multiplyExact(chunk.getX(), 16);
        int blockZ = Math.multiplyExact(chunk.getZ(), 16);
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     irisEngine.openGenerationHistoryCoordinateScope(blockX, blockZ)) {
            return requiredQuery.get();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to scope an Iris locator query at chunk "
                    + chunk.getX() + "," + chunk.getZ() + ".", exception);
        }
    }
}
