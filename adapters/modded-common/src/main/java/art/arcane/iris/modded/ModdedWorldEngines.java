/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.modded;

import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeDimensionRuntime;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldDimensions;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldGenerators;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.world.history.GenerationActivation;
import art.arcane.iris.world.history.GenerationAdmission;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationEpochContractFactory;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationAdmission;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.IrisBoundarySignatureSampler;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionRuntimeContract;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.spi.IrisPlatforms;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ModdedWorldEngines {
    private static final ConcurrentHashMap<NativeWorld, Engine> ENGINES = new ConcurrentHashMap<>();

    private ModdedWorldEngines() {
    }

    public static Engine get(
            NativeWorld level,
            String pack,
            String dimensionKey,
            long seedOverride,
            ModdedGenerationMode generationMode
    ) {
        Engine existing = ENGINES.get(level);
        if (existing != null) {
            return existing;
        }
        return ENGINES.computeIfAbsent(level,
                (NativeWorld l) -> createAndApplyWorldBoundary(
                        l,
                        pack,
                        dimensionKey,
                        seedOverride,
                        generationMode
                ));
    }

    public static Collection<Engine> activeEngines() {
        return new ArrayList<>(ENGINES.values());
    }

    public static void evict(NativeWorld level) {
        try {
            evictOrThrow(level);
        } catch (Throwable e) {
            ModdedIrisLog.error("Iris engine evict close failed for {}", level.name(), e);
        }
    }

    static List<String> evictUnpublished(NativeModdedServer server, Set<String> levelKeys) {
        List<String> evicted = new ArrayList<>();
        for (NativeWorld level : new ArrayList<>(ENGINES.keySet())) {
            if (!levelKeys.contains(level.name())
                    || NativeDimensionRuntime.sameWorld(server.world(level.name()), level)) {
                continue;
            }
            evict(level);
            evicted.add(level.name());
        }
        return evicted;
    }

    static void evictOrThrow(NativeWorld level) {
        Engine[] removed = new Engine[1];
        ENGINES.computeIfPresent(level, (NativeWorld ignored, Engine current) -> {
            close(current);
            removed[0] = current;
            return null;
        });
        if (removed[0] == null) {
            return;
        }
        ModdedIrisLog.info("Iris engine evicted for {}", level.name());
    }

    static Engine prepareReplacement(
            NativeWorld level,
            String pack,
            String dimensionKey,
            long seedOverride,
            ModdedGenerationMode generationMode
    ) {
        return create(level, pack, dimensionKey, seedOverride, generationMode);
    }

    static void installReplacement(NativeWorld level, Engine replacement) {
        NativeWorld activeLevel = Objects.requireNonNull(level);
        Engine activeReplacement = Objects.requireNonNull(replacement);
        ENGINES.compute(activeLevel, (NativeWorld ignored, Engine current) -> {
            if (current != null && current != activeReplacement) {
                close(current);
            }
            return activeReplacement;
        });
    }

    static PreparedPack preparePersistent(
            NativeModdedServer server,
            ModdedDimensionRegistryStore.PersistentDimension dimension
    ) {
        ModdedEngineBootstrap.bind();
        return prepared(ModdedGenerationHistoryStorage.prepareRestore(
                server,
                dimension.id(),
                dimension.pack(),
                dimension.dimension(),
                dimension.seed()
        ));
    }

    static PreparedPack prepareCreated(
            NativeModdedServer server,
            ModdedDimensionRegistryStore.PersistentDimension dimension
    ) {
        ModdedEngineBootstrap.bind();
        return prepared(ModdedGenerationHistoryStorage.prepareCreate(
                server,
                dimension.id(),
                dimension.pack(),
                dimension.dimension(),
                dimension.seed()
        ));
    }

    private static PreparedPack prepared(ModdedGenerationHistoryStorage.PreparedHistory prepared) {
        try {
            ModdedDimensionMetadata.warmConfiguredPack(prepared.active().packRoot().toFile(), prepared.active().dimensionKey());
            return new PreparedPack(prepared.active(), prepared.lease(), loadPack(prepared.active()));
        } catch (RuntimeException | Error failure) {
            prepared.lease().close();
            throw failure;
        }
    }

    static Engine createPrepared(NativeWorld level, long seedOverride, PreparedPack prepared) {
        ModdedEngineBootstrap.bind();
        long seed = seedOverride == Long.MIN_VALUE ? level.seed() : seedOverride;
        try (prepared) {
            return attachHistoryEngine(level, seed, prepared.active(), prepared.take());
        } catch (IOException failure) {
            throw new IllegalStateException("Iris generation history could not initialize runtime routing for '"
                    + level.name() + "'.", failure);
        }
    }

    static Engine createStudio(NativeWorld level, String pack, String dimensionKey, long seed) {
        ModdedEngineBootstrap.bind();
        return createTransientStudioEngine(level, pack, dimensionKey, seed);
    }

    static void installPrepared(NativeWorld level, Engine engine) {
        applyWorldBoundary(level, engine);
        installReplacement(level, engine);
    }

    static void closeUnregistered(Engine engine) {
        close(engine);
        ENGINES.entrySet().removeIf((Map.Entry<NativeWorld, Engine> entry) -> entry.getValue() == engine);
    }

    private static Engine createAndApplyWorldBoundary(
            NativeWorld level,
            String pack,
            String dimensionKey,
            long seedOverride,
            ModdedGenerationMode generationMode
    ) {
        Engine engine = create(level, pack, dimensionKey, seedOverride, generationMode);
        applyWorldBoundary(level, engine);
        return engine;
    }

    private static void applyWorldBoundary(NativeWorld level, Engine engine) {
        try {
            engine.getPlatformHooks().applyWorldBoundary(engine);
        } catch (Throwable failure) {
            try {
                close(engine);
            } catch (Throwable cleanupError) {
                failure.addSuppressed(cleanupError);
            }
            if (failure instanceof Error fatal) {
                throw fatal;
            }
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Failed to apply Iris world boundary for '"
                    + level.name() + "'.", failure);
        }
    }

    private static Engine create(
            NativeWorld level,
            String pack,
            String dimensionKey,
            long seedOverride,
            ModdedGenerationMode generationMode
    ) {
        ModdedEngineBootstrap.bind();
        long seed = seedOverride == Long.MIN_VALUE ? level.seed() : seedOverride;
        ModdedGenerationMode requiredMode = Objects.requireNonNull(generationMode, "generationMode");
        if (requiredMode == ModdedGenerationMode.TRANSIENT_STUDIO) {
            return createTransientStudioEngine(level, pack, dimensionKey, seed);
        }
        ModdedGenerationHistoryStorage.ActivePack active = ModdedGenerationHistoryStorage.openOrCreate(
                level,
                pack,
                dimensionKey,
                seed
        );
        try {
            return createHistoryEngine(level, seed, active);
        } catch (IOException failure) {
            throw new IllegalStateException("Iris generation history could not initialize runtime routing for '"
                    + level.name() + "'.", failure);
        }
    }

    private static Engine createHistoryEngine(
            NativeWorld level,
            long seed,
            ModdedGenerationHistoryStorage.ActivePack opened
    ) throws IOException {
        GenerationHistory history = opened.history();
        try (GenerationAdmission.RuntimeLease startupAdmission = history.retainRuntime()) {
            history.prepareCurrentGenerator(IrisSettings.get().getGenerator().getGenerationTransitionWidthBlocks());
            ModdedGenerationHistoryStorage.ActivePack active = ModdedGenerationHistoryStorage.resolveActive(history, null);
            return attachHistoryEngine(level, seed, active, loadPack(active));
        }
    }

    private static IrisEngine attachHistoryEngine(
            NativeWorld level,
            long seed,
            ModdedGenerationHistoryStorage.ActivePack active,
            LoadedPack loaded
    ) throws IOException {
        GenerationHistory history = active.history();
        long openedActivationId = history.activeActivation().activationId();
        IrisEngine candidate = buildEngine(level, seed, active, loaded);
        boolean ready = false;
        try {
            GenerationHistoryRuntimeRouter router = candidate.attachGenerationHistory(
                    history,
                    IrisBoundarySignatureSampler.INSTANCE,
                    IrisSettings.get().getGenerator().getGenerationTransitionWidthBlocks()
            );
            router.preloadActiveRuntimes();
            if (history.activeActivation().activationId() != openedActivationId) {
                close(candidate);
                ModdedGenerationHistoryStorage.ActivePack promoted =
                        ModdedGenerationHistoryStorage.resolveActive(history, null);
                candidate = buildEngine(level, seed, promoted, loadPack(promoted));
                router = GenerationHistoryRuntimeRouter.attach(
                        candidate,
                        history,
                        IrisBoundarySignatureSampler.INSTANCE
                );
                router.preloadActiveRuntimes();
            }
            requireReady(candidate, level, ModdedGenerationMode.PERSISTENT_RESTORE);
            ready = true;
            ModdedIrisLog.info("Iris engine up for {}: pack={} dim={} seed={} height={}..{} activation={}",
                    level.name(),
                    candidate.getData().getDataFolder().getAbsolutePath(),
                    candidate.getDimension().getLoadKey(),
                    seed,
                    candidate.getDimension().getMinHeight(),
                    candidate.getDimension().getMaxHeight(),
                    history.activeActivation().activationId());
            return candidate;
        } finally {
            if (!ready) {
                close(candidate);
            }
        }
    }

    private static LoadedPack loadPack(ModdedGenerationHistoryStorage.ActivePack active) {
        File packDir = active.packRoot().toFile();
        PackValidationRegistry.requireLoadable(active.packRoot());
        IrisData data = IrisData.openRuntime(packDir);
        boolean loaded = false;
        try {
            data.bindGenerationRegistryContract(active.history().activeEpoch().registryContract());
            IrisDimension dimension = data.getDimensionLoader().load(active.dimensionKey());
            if (dimension == null) {
                ModdedIrisLog.error("Iris immutable generation pack at {} does not contain dimension '{}' (expected dimensions/{}.json).",
                        packDir.getAbsolutePath(), active.dimensionKey(), active.dimensionKey());
                throw new IllegalStateException("Iris dimension '" + active.dimensionKey()
                        + "' missing from immutable pack " + packDir.getAbsolutePath());
            }
            data.generationPackFingerprint();
            loaded = true;
            return new LoadedPack(data, dimension);
        } finally {
            if (!loaded) {
                data.close();
            }
        }
    }

    private static IrisEngine buildEngine(
            NativeWorld level,
            long seed,
            ModdedGenerationHistoryStorage.ActivePack active,
            LoadedPack loaded
    ) throws IOException {
        IrisData data = loaded.data();
        IrisDimension dimension = loaded.dimension();
        boolean runtimeOwnsData = false;
        try {
            validateDimensionContract(active.dimensionContract(), dimension, level);
            File worldFolder = NativeModdedServer.forWorld(level).dimensionFolder(level.name()).toFile();
            IrisWorld world = buildWorld(level, seed, dimension, worldFolder);
            GenerationHistory history = active.history();
            GenerationActivation activation = history.activeActivation();
            GenerationEpoch epoch = history.activeEpoch();
            TransitionGenerationPlan transitionPlan = activation.isInitial()
                    ? null
                    : history.transitionPlan(activation.activationId());
            data.bindGenerationRegistryContract(epoch.registryContract());
            IrisEngine engine = new IrisEngine(
                    new EngineTarget(world, dimension, data),
                    IrisEngine.InitializationMode.RUNTIME,
                    history.paths().activationMantleRoot(activation.activationId()),
                    epoch.kernelVersion(),
                    transitionPlan);
            runtimeOwnsData = true;
            return engine;
        } finally {
            if (!runtimeOwnsData) {
                data.close();
            }
        }
    }

    private static IrisData studioCopy(File folder) {
        try {
            var source = folder.toPath().toRealPath();
            var fingerprint = GenerationPackFingerprint.compute(source,
                    GenerationPackFingerprint.CURRENT_VERSION);
            return IrisData.openStudioCopy(source, fingerprint);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Cannot capture Studio pack " + folder, failure);
        }
    }

    private static IrisEngine createTransientStudioEngine(
            NativeWorld level,
            String pack,
            String dimensionKey,
            long seed
    ) {
        File packDir = resolvePack(pack, dimensionKey);
        PackValidationRegistry.requireLoadable(packDir.toPath());
        IrisData data = studioCopy(packDir);
        boolean runtimeOwnsData = false;
        boolean ready = false;
        IrisEngine engine = null;
        try {
            IrisDimension dimension = data.getDimensionLoader().load(dimensionKey);
            if (dimension == null) {
                throw new IllegalStateException("Transient Iris Studio pack does not contain dimension '"
                        + dimensionKey + "'.");
            }
            File worldFolder = NativeModdedServer.forWorld(level).dimensionFolder(level.name()).toFile();
            IrisWorld world = buildWorld(level, seed, dimension, worldFolder);
            try {
                var registry = GenerationRegistryContractFactory.create(
                        data, dimension, data.generationPackFingerprint());
                data.bindGenerationRegistryContract(registry);
            } catch (java.io.IOException failure) {
                throw new IllegalStateException("Cannot capture Studio registry " + packDir, failure);
            }
            engine = new IrisEngine(
                    new EngineTarget(world, dimension, data),
                    IrisEngine.InitializationMode.STUDIO
            );
            runtimeOwnsData = true;
            engine.configureStudioGenerationSource(packDir.toPath());
            requireReady(engine, level, ModdedGenerationMode.TRANSIENT_STUDIO);
            ready = true;
            ModdedIrisLog.info("Iris transient Studio engine up for {}: pack={} dim={} seed={} height={}..{}",
                    level.name(),
                    packDir.getAbsolutePath(),
                    dimension.getLoadKey(),
                    seed,
                    dimension.getMinHeight(),
                    dimension.getMaxHeight());
            return engine;
        } finally {
            if (!ready && engine != null) {
                close(engine);
            } else if (!runtimeOwnsData) {
                data.close();
            }
        }
    }

    private static IrisWorld buildWorld(
            NativeWorld level,
            long seed,
            IrisDimension dimension,
            File worldFolder
    ) {
        return IrisWorld.builder()
                .platformIdentity(level.name())
                .name(level.name().replace(':', '_'))
                .seed(seed)
                .worldFolder(worldFolder)
                .minHeight(dimension.getMinHeight())
                .maxHeight(dimension.getMaxHeight())
                .platformWorld(level)
                .build();
    }

    private static void requireReady(
            IrisEngine engine,
            NativeWorld level,
            ModdedGenerationMode generationMode
    ) {
        if (engine.isClosed() || engine.getComplex() == null) {
            throw new IllegalStateException("Iris engine for " + level.name()
                    + " did not initialize a ready runtime");
        }
        if (generationMode.historyRequired()
                && engine.getGenerationHistoryRuntimeRouter().isEmpty()) {
            throw new IllegalStateException("Persistent Iris engine for " + level.name()
                    + " did not initialize a generation-history runtime router");
        }
        if (!generationMode.historyRequired()
                && (!engine.isStudio() || engine.getGenerationHistoryRuntimeRouter().isPresent())) {
            throw new IllegalStateException("Transient Iris Studio engine for "
                    + level.name() + " has an invalid history mode");
        }
    }

    private static void validateDimensionContract(
            GenerationEpoch.DimensionContract recorded,
            IrisDimension dimension,
            NativeWorld level
    ) {
        GenerationEpoch.DimensionContract loaded = GenerationEpochContractFactory.create(
                dimension,
                dimension.getLoadKey(),
                recorded.dimensionTypeKey()
        );
        if (!recorded.equals(loaded)) {
            throw new IllegalStateException("Immutable Iris dimension contract changed for '"
                    + level.name() + "'.");
        }
        NativeWorldDimensions.Settings actualType = NativeWorldDimensions.settings(level);
        String actualTypeKey = "inline".equals(actualType.key()) ? "<unregistered>" : actualType.key();
        IrisDimensionRuntimeContract expected = new IrisDimensionRuntimeContract(
                recorded.dimensionTypeKey(),
                recorded.minHeight(),
                recorded.height(),
                recorded.logicalHeight());
        IrisDimensionRuntimeContract actual = new IrisDimensionRuntimeContract(
                actualTypeKey,
                actualType.minimumHeight(),
                (actualType.maximumHeight() - actualType.minimumHeight()),
                actualType.logicalHeight());
        String runtimeName = "Modded level '" + level.name() + "'";
        if (dimension.hasBorrowedDimensionType()) {
            if (!recorded.dimensionTypeKey().equals(dimension.getBorrowedDimensionType().trim())) {
                throw new IllegalStateException("Immutable Iris dimension contract for '" + level.name()
                        + "' records dimension type " + recorded.dimensionTypeKey() + ", but its pack borrows "
                        + dimension.getBorrowedDimensionType().trim() + ".");
            }
            expected.requireBorrowedFit(runtimeName, actual);
            return;
        }
        expected.requireExact(runtimeName, actual);
        expected.requireHeight(runtimeName, level.minHeight(), (level.maxHeight() - level.minHeight()));
    }

    public static File packFolder(String pack) {
        return IrisPlatforms.get().packsFolderNoCreate(pack);
    }

    static File resolvePack(String pack, String dimensionKey) {
        File packDir = packFolder(pack);
        if (packDir.isDirectory()) {
            return packDir;
        }

        ModdedIrisLog.error("===============================================================");
        ModdedIrisLog.error("Iris pack '{}' is not installed.", pack);
        ModdedIrisLog.error("Expected a pack folder at: {}", packDir.getAbsolutePath());
        ModdedIrisLog.error("Install an Iris pack there (the folder must contain dimensions/{}.json) and restart the server.", dimensionKey);
        ModdedIrisLog.error("===============================================================");
        throw new IllegalStateException("Iris pack not installed: " + packDir.getAbsolutePath());
    }

    private static void close(Engine engine) {
        if (engine != null && !engine.isClosed()) {
            engine.close();
        }
    }

    private record LoadedPack(IrisData data, IrisDimension dimension) {
        private LoadedPack {
            data = Objects.requireNonNull(data, "data");
            dimension = Objects.requireNonNull(dimension, "dimension");
        }
    }

    static final class PreparedPack implements AutoCloseable {
        private final ModdedGenerationHistoryStorage.ActivePack active;
        private final GenerationAdmission.RuntimeLease lease;
        private LoadedPack loaded;

        private PreparedPack(
                ModdedGenerationHistoryStorage.ActivePack active,
                GenerationAdmission.RuntimeLease lease,
                LoadedPack loaded
        ) {
            this.active = Objects.requireNonNull(active, "active");
            this.lease = Objects.requireNonNull(lease, "lease");
            this.loaded = Objects.requireNonNull(loaded, "loaded");
        }

        ModdedGenerationHistoryStorage.ActivePack active() {
            return active;
        }

        private synchronized LoadedPack take() {
            LoadedPack taken = loaded;
            if (taken == null) {
                throw new IllegalStateException("Iris prepared pack for " + active.packRoot() + " was already used");
            }
            loaded = null;
            return taken;
        }

        @Override
        public synchronized void close() {
            LoadedPack unused = loaded;
            loaded = null;
            try {
                if (unused != null) {
                    unused.data().close();
                }
            } finally {
                lease.close();
            }
        }
    }

    public static void shutdown() {
        Throwable failure = null;
        for (Map.Entry<NativeWorld, Engine> entry : new ArrayList<>(ENGINES.entrySet())) {
            NativeWorld level = entry.getKey();
            Engine engine = entry.getValue();
            try {
                // Latch the generator's unloading flag BEFORE closing (unbindEngine sets it,
                // then evicts): late chunk work would otherwise see a closed engine and
                // silently rebuild a fresh engine + Mantle that no teardown stage ever
                // closes, writing plates after the final save.
                IrisModdedChunkGenerator generator = NativeWorldGenerators.find(level, IrisModdedChunkGenerator.class);
                if (generator != null) {
                    generator.unbindEngine(level);
                } else {
                    close(engine);
                    if (!ENGINES.remove(level, engine) && ENGINES.containsKey(level)) {
                        throw new IllegalStateException("Iris engine mapping changed during shutdown for "
                                + level.name());
                    }
                }
                ModdedIrisLog.info("Iris engine closed for {}", level.name());
            } catch (Throwable e) {
                ModdedIrisLog.error("Iris engine close failed for {}", level.name(), e);
                if (failure == null) {
                    failure = e;
                } else if (e != failure) {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw new IllegalStateException("One or more Iris engines failed to close; failed mappings were retained", failure);
        }
    }
}
