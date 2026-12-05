package art.arcane.iris.studio;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * A server whose worlds live in memory. Every action the coordinator asks of it is written to {@link #steps}, so a
 * test reads the order of an open or close as a list.
 */
final class FakeStudioWorlds implements StudioWorldPort {
    static final String INSTALLED_DIMENSION = "overworld";
    static final StudioEntryPoint ENTRY = new StudioEntryPoint(8.5D, 72D, -3.5D, 90F, 10F);

    final List<String> steps = new ArrayList<>();
    final Set<String> installedDimensions = new HashSet<>(Set.of(INSTALLED_DIMENSION));
    final Map<String, FakeWorld> loaded = new LinkedHashMap<>();
    final Set<String> stuckWorlds = new HashSet<>();
    final List<StudioWorldCreation> creations = new ArrayList<>();
    final Path levelRoot;
    final Path storageRoot;
    PlayerIdentity onlinePlayer;
    boolean teleportSucceeds = true;
    boolean evacuationSucceeds = true;
    boolean createsGenerator = true;
    boolean resolvesEntry = true;
    RuntimeException creationFailure;
    FakeRuntime runtime;

    FakeStudioWorlds(Path levelRoot, Path storageRoot) {
        this.levelRoot = levelRoot;
        this.storageRoot = storageRoot;
    }

    /** A world the server already has loaded, with the generator a past open left behind. */
    FakeRuntime loadWorld(String worldName) {
        FakeWorld world = new FakeWorld(worldName);
        loaded.put(worldName, world);
        runtime = new FakeRuntime(this, world);
        return runtime;
    }

    @Override
    public boolean isInstalledDimension(String dimensionKey) {
        steps.add("find dimension " + dimensionKey);
        return installedDimensions.contains(dimensionKey);
    }

    @Override
    public NativeWorld createWorld(StudioWorldCreation creation) {
        steps.add("create world");
        creations.add(creation);
        creation.stageProgress().accept(0.5D, "Creating world");
        creation.phaseTimings().accept("load_world", 1L);
        if (creationFailure != null) {
            throw creationFailure;
        }
        loadWorld(creation.worldName());
        return loaded.get(creation.worldName());
    }

    @Override
    public Optional<StudioWorldRuntime> generatorOf(NativeWorld world) {
        return createsGenerator ? Optional.of(runtime) : Optional.empty();
    }

    @Override
    public CompletableFuture<Void> finishEntryBootstrap(NativeWorld world, StudioWorldRuntime generator) {
        steps.add("finish entry bootstrap");
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void abandonEntryBootstrap(NativeWorld world, Throwable failure) {
        steps.add("abandon entry bootstrap");
    }

    @Override
    public CompletableFuture<Boolean> applyStudioRules(NativeWorld world) {
        steps.add("apply studio rules");
        return CompletableFuture.completedFuture(true);
    }

    @Override
    public void prepareGenerator(NativeWorld world) {
        steps.add("prepare generator");
    }

    @Override
    public Optional<StudioEntryPoint> resolveEntry(NativeWorld world, StudioWorldRuntime generator) {
        steps.add("resolve entry");
        return resolvesEntry ? Optional.of(ENTRY) : Optional.empty();
    }

    @Override
    public Optional<PlayerIdentity> findOnlinePlayer(String playerName) {
        return Optional.ofNullable(onlinePlayer).filter(player -> player.name().equalsIgnoreCase(playerName));
    }

    @Override
    public CompletableFuture<Boolean> teleport(UUID playerId, NativeWorld world, StudioEntryPoint entry, StudioArrival arrival) {
        steps.add("teleport " + playerId + " to " + world.name() + " as " + arrival);
        return CompletableFuture.completedFuture(teleportSucceeds);
    }

    @Override
    public String logicalWorldName(IrisWorld target) {
        return target.name();
    }

    @Override
    public Optional<NativeWorld> loadedWorld(String worldName) {
        return Optional.ofNullable(loaded.get(worldName));
    }

    @Override
    public CompletableFuture<Boolean> evacuate(NativeWorld world) {
        steps.add("evacuate " + world.name());
        return CompletableFuture.completedFuture(evacuationSucceeds);
    }

    @Override
    public void beginCloseMaintenance(NativeWorld world) {
        steps.add("begin maintenance " + world.name());
    }

    @Override
    public void endCloseMaintenance(NativeWorld world) {
        steps.add("end maintenance " + world.name());
    }

    @Override
    public CompletableFuture<Boolean> unload(NativeWorld world) {
        steps.add("unload " + world.name());
        if (!stuckWorlds.contains(world.name())) {
            loaded.remove(world.name());
        }
        return CompletableFuture.completedFuture(true);
    }

    @Override
    public File managedStorageRoot(String worldName) {
        return storageRoot.resolve(worldName).toFile();
    }

    @Override
    public Path levelRoot() {
        return levelRoot;
    }

    static final class FakeRuntime implements StudioWorldRuntime {
        private final FakeStudioWorlds server;
        private final EngineTarget target;
        CompletableFuture<Void> closing = CompletableFuture.completedFuture(null);
        int initialEntriesCompleted;

        private FakeRuntime(FakeStudioWorlds server, FakeWorld world) {
            this.server = server;
            this.target = new EngineTarget(IrisWorld.builder().name(world.name()).platformWorld(world).build(), null, null);
        }

        @Override
        public Engine getEngine() {
            return null;
        }

        @Override
        public EngineTarget getTarget() {
            return target;
        }

        @Override
        public void completeInitialEntry() {
            initialEntriesCompleted++;
        }

        @Override
        public CompletableFuture<Void> quiesceStudioUpdatesAsync() {
            server.steps.add("quiesce studio updates");
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> closeAsync() {
            server.steps.add("close generator");
            return closing;
        }
    }

    record FakeWorld(String name) implements NativeWorld {
        @Override
        public long seed() {
            return 0L;
        }

        @Override
        public int minHeight() {
            return -64;
        }

        @Override
        public int maxHeight() {
            return 320;
        }

        @Override
        public NativeBlockState getBlock(int x, int y, int z) {
            throw new UnsupportedOperationException("Studio lifecycle never reads blocks");
        }

        @Override
        public void setBlock(int x, int y, int z, NativeBlockState block, int flags) {
            throw new UnsupportedOperationException("Studio lifecycle never writes blocks");
        }

        @Override
        public NativeBiome getBiome(int x, int y, int z) {
            throw new UnsupportedOperationException("Studio lifecycle never reads biomes");
        }

        @Override
        public boolean isChunkLoaded(int chunkX, int chunkZ) {
            return false;
        }

        @Override
        public long getTime() {
            return 0L;
        }

        @Override
        public boolean isStorming() {
            return false;
        }

        @Override
        public boolean isThundering() {
            return false;
        }

        @Override
        public Object nativeHandle() {
            return this;
        }
    }
}
