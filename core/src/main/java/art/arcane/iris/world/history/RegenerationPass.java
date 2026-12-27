package art.arcane.iris.world.history;

import art.arcane.iris.generation.mantle.CustomBlockOwnership;
import art.arcane.iris.generation.mantle.DeferredPlacementRecords;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.WrongEngineBroException;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.runtime.RegenerationService;
import art.arcane.iris.world.runtime.RegenerationService.Result;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeGenerationScope;
import art.arcane.volmlib.nativelib.terrain.NativePlacementFailures;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** A private runtime shares its placement margin across the pass. Only the requested
 * chunk crosses into the live mantle, after an existing chunk has been located. */
public final class RegenerationPass<B, G> implements RegenerationService.Pass {
    public record Buffer<B>(B value, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes) {}
    public record Receipt(long activation, byte[] bytes) {}

    /** @param <G> how the platform keeps the ground of a chunk */
    public interface Platform<B, G> {
        /** Loads a chunk with its entities and keeps it until it is closed. Never makes one. */
        Held hold(int x, int z);
        /** A buffer for a chunk that is held, with what the platform reads from the old one. */
        Buffer<B> buffer(int x, int z) throws Exception;
        /** A buffer for the terrain of a chunk that only shows its ground to those around it. */
        Buffer<B> buffer();
        /** @param terrain asked for once and in the scope of the chunk, when something looks at one of its blocks */
        G ground(int x, int z, Supplier<B> terrain);
        void schedule(int x, int z, Runnable task);
        void apply(int x, int z, B buffer, Receipt receipt, Runnable installMantle,
                   IrisEngine.GenerationRuntimeBinding scratch) throws Exception;
        /** Places structures and features into the buffer, on the worker thread and in the scope of the runtime that filled it. */
        void content(int x, int z, B buffer, Surroundings<G> surroundings) throws Exception;
    }

    public interface Held extends AutoCloseable {
        /** Gives false for a chunk that was never finished. */
        CompletableFuture<Boolean> loaded();
        /** Completes once the light follows what is written into the chunk now. */
        CompletableFuture<?> light();
        @Override void close();
    }

    /** The replaced chunk and those around it, as the private runtime makes them. */
    public interface Surroundings<G> {
        G at(int x, int z);
        /** Runs work in the generation scope of a chunk. */
        void within(int x, int z, Runnable work);
    }

    private final IrisEngine engine;
    private final Platform<B, G> platform;
    private final GenerationHistoryRuntimeRouter router;
    private final GenerationHistory.PackSource pack;
    private final IrisEngine.GenerationRuntimeBinding scratch;
    private final long session;
    private final Path work;
    private final RegenerationHold hold;
    private final RegenerationSurroundings<B, G> surroundings;
    private final Set<NativePlacementFailures.UnplacedStructure> unplaced = new HashSet<>();
    private boolean changed;

    /** @param area every chunk that will get its turn */
    public RegenerationPass(IrisEngine engine, Platform<B, G> platform, List<int[]> area) throws Exception {
        this.engine = engine;
        this.platform = platform;
        hold = new RegenerationHold(platform::hold);
        surroundings = new RegenerationSurroundings<>(area.stream().map(chunk -> new RegenerationPosition(chunk[0], chunk[1])).toList(), new Maker());
        try (var preparation = engine.getGenerationSessions().reserveStudioPreparation();
             var lease = engine.acquireGenerationLease("regeneration snapshot")) {
            session = lease.sessionId();
            router = engine.getGenerationHistoryRuntimeRouter().orElse(null);
            pack = router == null ? null : router.history().packSource(0, 0, GenerationHistory.PackUse.ACTIVE);
            work = Files.createTempDirectory("iris-regen-");
            try {
                scratch = buildRuntime();
            } catch (Throwable failure) {
                AtomicDirectoryPublisher.deleteTree(work);
                throw failure;
            }
        }
    }

    private IrisEngine.GenerationRuntimeBinding buildRuntime() throws IOException {
        var active = engine.getActiveGenerationRuntimeBinding();
        Path source;
        if (pack == null) {
            Path live = active.target().getData().getDataFolder().toPath();
            source = work.resolve("pack");
            GenerationPackRepository.copyPackTree(live, source);
            int version = GenerationPackFingerprint.CURRENT_VERSION;
            if (!GenerationPackFingerprint.compute(live, version).equals(GenerationPackFingerprint.compute(source, version))) {
                throw new IOException("Pack changed while capturing regeneration snapshot.");
            }
        } else {
            source = pack.root();
        }
        IrisData data = IrisData.openRuntime(source.toFile());
        try {
            if (pack != null) data.bindGenerationRegistryContract(pack.epoch().registryContract());
            else if (active.target().getData().hasGenerationRegistryContract()) {
                data.bindGenerationRegistryContract(active.target().getData().studioRegistryContract());
            }
            var dimension = data.getDimensionLoader().load(active.target().getDimension().getLoadKey());
            if (dimension == null) throw new IOException("Missing dimension in regeneration pack " + source);
            return engine.buildDetachedGenerationRuntime(new EngineTarget(engine.getWorld(), dimension, data),
                    work.resolve("mantle"), active.kernelVersion(), null);
        } catch (Throwable failure) {
            if (!data.isClosed()) data.close();
            throw failure;
        }
    }

    private void generate(int x, int z, Buffer<B> buffer) {
        try {
            engine.generate(x << 4, z << 4, buffer.blocks(), buffer.biomes(), false);
        } catch (WrongEngineBroException failure) {
            throw new IllegalStateException("The private runtime does not own chunk " + x + "," + z, failure);
        }
    }

    private final class Maker implements RegenerationSurroundings.Maker<B, G> {
        @Override
        public G ground(int x, int z, Supplier<B> terrain) {
            return platform.ground(x, z, terrain);
        }

        @Override
        public B terrain(int x, int z) {
            Buffer<B> buffer = platform.buffer();
            generate(x, z, buffer);
            return buffer.value();
        }

        /** Without a history the scope of the private runtime is open already, and it serves every chunk. */
        @Override
        public void within(int x, int z, Runnable work) {
            try (var route = router == null ? null : router.openRoute(x, z, scratch);
                 var scope = route == null ? null : route.openRuntimeScope()) {
                work.run();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    @Override
    public boolean current() {
        if (engine.isShuttingDown()) throw new IllegalStateException("Regeneration world closed.");
        // Studio temporarily closes session admission while promoting the next runtime.
        return !engine.isClosing() && session == engine.getGenerationSessionId()
                && (pack == null || pack.activation().equals(router.history().activeActivation()));
    }

    @Override
    public Result regenerate(int x, int z, BooleanSupplier stopped) throws Exception {
        try {
            return hold.moveTo(x, z) ? replace(x, z, stopped) : Result.SKIPPED;
        } finally {
            surroundings.leave(x, z);
        }
    }

    private Result replace(int x, int z, BooleanSupplier stopped) throws Exception {
        if (stopped.getAsBoolean() || !current()) return Result.STALE;
        Buffer<B> buffer = platform.buffer(x, z);
        try (Replacement replacement = new Replacement(x, z)) {
            try (var preparation = engine.getGenerationSessions().reserveStudioPreparation();
                 var lease = engine.acquireGenerationLease("prepare regeneration")) {
                if (stopped.getAsBoolean() || !current()) return Result.STALE;
                replacement.prepare(buffer);
            }
            if (stopped.getAsBoolean() || !current()) return Result.STALE;
            // Loot needs the saved biome, and the server thread never waits for a read.
            if (router != null) router.biomes().readChunkAsync(x, z).exceptionally(unavailable -> null).join();
            Result result = RegenerationService.onOwner(task -> platform.schedule(x, z, task),
                    () -> replacement.apply(buffer.value(), stopped));
            if (result == Result.APPLIED) hold.written(x, z);
            if (result == Result.APPLIED && router != null) {
                changed = true;
                router.publishReplacement(x, z, replacement.entry.after());
            }
            if (result == Result.APPLIED) unplaced.addAll(replacement.unplaced);
            return result;
        }
    }

    @Override
    public int unplacedStructures() {
        return unplaced.size();
    }

    private final class Replacement implements AutoCloseable {
        private final int x;
        private final int z;
        private final Set<NativePlacementFailures.UnplacedStructure> unplaced = new HashSet<>();
        private RegenerationJournal.Entry entry;
        private Path journal;
        private GenerationSessionLease writing;
        private boolean attempted;
        private Runnable install;
        private Runnable restore;

        private Replacement(int x, int z) {
            this.x = x;
            this.z = z;
        }

        private void prepare(Buffer<B> buffer) throws Exception {
            byte[] before = RegenerationJournal.snapshot(engine, x, z);
            MantleChunk<Matter> previous = RegenerationJournal.decode(engine, before);
            byte[] after;
            try (var route = router == null ? null : router.openRoute(x, z, scratch);
                 var scope = route == null ? engine.openGenerationRuntimeScope(scratch) : route.openRuntimeScope()) {
                generate(x, z, buffer);
                surroundings.replace(x, z, buffer.value());
                RegenerationJournal.keepStructureOwners(engine, x, z, previous);
                try (NativeGenerationScope collecting = NativePlacementFailures.collectUnplaced(unplaced)) {
                    platform.content(x, z, buffer.value(), surroundings);
                }
                after = RegenerationJournal.snapshot(engine, x, z);
                if (route != null) {
                    var records = route.captureReplacement((localX, y, localZ) -> {
                        NativeBlockState state = buffer.blocks().getRaw(localX, y, localZ);
                        return state == null || state.isAir() || state.isFluid();
                    });
                    byte[] receipt = NativeTerrainReceipt.encode(route.naturalTerrain().orElseThrow(),
                            records.owner(), route.epoch().epochId());
                    entry = new RegenerationJournal.Entry(x, z, RegenerationJournal.Records.read(router.history(), x, z),
                            records, before, after, receipt);
                }
            }
            var next = RegenerationJournal.decode(engine, after);
            // Preserve the integration tokens until the live update can remove the old custom blocks.
            for (var old : DeferredPlacementRecords.snapshot(previous, CustomBlockOwnership.class)) {
                var pos = old.position();
                next.getOrCreate(pos.y() >> 4).slice(CustomBlockOwnership.class)
                        .set(pos.x() & 15, pos.y() & 15, pos.z() & 15, old.value().invalidate());
            }
            install = () -> RegenerationJournal.install(engine, x, z, next);
            restore = () -> RegenerationJournal.install(engine, x, z, previous);
            if (entry != null) journal = RegenerationJournal.prepare(router.history(), entry);
        }

        private Result apply(B buffer, BooleanSupplier stopped) throws Exception {
            // Never wait behind a transition on the server thread. Transfer the lease to
            // the worker until the matching history write has finished.
            writing = engine.getGenerationSessions().tryAcquireForEngine(engine, "apply regeneration").orElse(null);
            if (writing == null) return Result.STALE;
            try {
                if (stopped.getAsBoolean() || !current()) return Result.STALE;
                Receipt receipt = entry == null ? null : new Receipt(entry.after().owner(), entry.receipt());
                platform.apply(x, z, buffer, receipt, () -> {
                    attempted = true;
                    install.run();
                }, scratch);
                engine.getWorldManager().onRegenerated(x, z);
                return Result.APPLIED;
            } catch (Throwable failure) {
                if (attempted) restore.run();
                throw failure;
            } finally {
                writing.detachThread();
            }
        }

        @Override
        public void close() throws IOException {
            try {
                if (!attempted && journal != null) Files.deleteIfExists(journal);
            } finally {
                if (writing != null) writing.close();
            }
        }
    }

    @Override
    public void close() throws Exception {
        try {
            if (changed && current()) {
                try (var lease = engine.acquireGenerationLease("regeneration checkpoint")) {
                    if (current()) {
                        IrisBoundarySignatureSampler.checkpoint(engine);
                        router.finishRegeneration();
                    }
                }
            }
        } finally {
            try {
                engine.closeDetachedGenerationRuntime(scratch);
            } finally {
                try {
                    AtomicDirectoryPublisher.deleteTree(work);
                } finally {
                    hold.close();
                }
            }
        }
    }
}
