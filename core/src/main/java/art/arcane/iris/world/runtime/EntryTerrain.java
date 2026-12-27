package art.arcane.iris.world.runtime;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeProgressMessages;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The terrain around the entry point of a new world while it is generated, and how much of it is there. */
public final class EntryTerrain {
    public static final long TIMEOUT_SECONDS = 600L;
    private static final long REPORT_INTERVAL_MILLIS = 100L;

    private final Engine engine;
    private final EntryArea area;
    private final int generatedBefore;
    private final CompletableFuture<Void> structures;

    private EntryTerrain(Engine engine, EntryArea area) {
        this.engine = engine;
        this.area = area;
        this.generatedBefore = engine.getGenerated();
        // A server generates few chunks at once, and each of them would plan what it meets alone.
        this.structures = Objects.requireNonNull(engine.prepareStructures(area.terrain(), () -> true), "structure preparation");
    }

    /** Starts the work the chunks share. Nothing else may generate in the world meanwhile, or the count is off. */
    public static EntryTerrain prepare(Engine engine, EntryArea area) {
        return new EntryTerrain(Objects.requireNonNull(engine, "engine"), Objects.requireNonNull(area, "area"));
    }

    /**
     * Waits for the chunks and reports the terrain while they generate, from the calling thread.
     *
     * @param terrain null until its generation has been prepared
     */
    public static <T> T await(
            CompletableFuture<T> chunks,
            Supplier<EntryTerrain> terrain,
            Consumer<Progress> report,
            long timeout,
            TimeUnit unit
    ) throws InterruptedException, ExecutionException, TimeoutException {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        while (true) {
            EntryTerrain current = terrain.get();
            if (current != null) {
                report.accept(current.progress());
            }
            long wait = Math.min(TimeUnit.MILLISECONDS.toNanos(REPORT_INTERVAL_MILLIS), deadline - System.nanoTime());
            try {
                return chunks.get(Math.max(0L, wait), TimeUnit.NANOSECONDS);
            } catch (TimeoutException generating) {
                if (deadline - System.nanoTime() <= 0L) {
                    throw generating;
                }
            }
        }
    }

    public Progress progress() {
        int total = area.terrainChunks();
        int generated = Math.max(0, Math.min(total, engine.getGenerated() - generatedBefore));
        if (generated == 0 && engine instanceof IrisEngine irisEngine && irisEngine.isGenerationCacheWarmPending()) {
            return new Progress(Stage.PREPARE_GENERATOR, 0, total);
        }
        return new Progress(generated == 0 && !structures.isDone() ? Stage.PLAN_STRUCTURES : Stage.GENERATE_CHUNKS, generated, total);
    }

    public enum Stage {
        PREPARE_GENERATOR,
        PLAN_STRUCTURES,
        GENERATE_CHUNKS
    }

    public record Progress(Stage stage, int generated, int total) {
        public double fraction() {
            return (double) generated / total;
        }

        public String text() {
            return switch (stage) {
                case PREPARE_GENERATOR -> IrisLanguage.text(RuntimeProgressMessages.STUDIO_STAGE_PREPARE_GENERATOR);
                case PLAN_STRUCTURES -> IrisLanguage.text(RuntimeProgressMessages.ENTRY_PLAN_STRUCTURES);
                case GENERATE_CHUNKS -> IrisLanguage.text(RuntimeProgressMessages.ENTRY_GENERATE_CHUNKS,
                        MessageArgument.trusted("done", generated),
                        MessageArgument.trusted("total", total));
            };
        }
    }
}
