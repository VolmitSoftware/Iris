package art.arcane.iris.world.lifecycle;

import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.bukkit.nms.NmsRuntimeInjectionTarget;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.FailurePropagation;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.world.runtime.RuntimeInjection;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import art.arcane.iris.world.ServerShutdownState;

public final class WorldLifecycleService {
    private static final long UNLOAD_TIMEOUT_SECONDS = 120L;
    private static volatile WorldLifecycleService instance;

    private final CapabilitySnapshot capabilities;
    private final ServerShutdownState serverShutdown;
    private final WorldLifecycleBackend worldsProviderBackend;
    private final WorldLifecycleBackend paperLikeRuntimeBackend;
    private final WorldLifecycleBackend bukkitPublicBackend;
    private final List<WorldLifecycleBackend> backends;
    private final Map<String, String> worldBackendByKey;

    public WorldLifecycleService(CapabilitySnapshot capabilities) {
        this(
                capabilities,
                new WorldsProviderBackend(capabilities),
                new PaperLikeRuntimeBackend(capabilities),
                new BukkitPublicBackend(capabilities),
                ServerShutdownState.fromNativeBinding()
        );
    }

    WorldLifecycleService(
            CapabilitySnapshot capabilities,
            WorldLifecycleBackend worldsProviderBackend,
            WorldLifecycleBackend paperLikeRuntimeBackend,
            WorldLifecycleBackend bukkitPublicBackend,
            ServerShutdownState serverShutdown
    ) {
        this.serverShutdown = Objects.requireNonNull(serverShutdown, "serverShutdown");
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
        this.worldsProviderBackend = Objects.requireNonNull(worldsProviderBackend, "worldsProviderBackend");
        this.paperLikeRuntimeBackend = Objects.requireNonNull(paperLikeRuntimeBackend, "paperLikeRuntimeBackend");
        this.bukkitPublicBackend = Objects.requireNonNull(bukkitPublicBackend, "bukkitPublicBackend");
        this.backends = List.of(worldsProviderBackend, paperLikeRuntimeBackend, bukkitPublicBackend);
        this.worldBackendByKey = new ConcurrentHashMap<>();
    }

    public static void reset() {
        synchronized (WorldLifecycleService.class) {
            instance = null;
        }
    }

    public static WorldLifecycleService get() {
        WorldLifecycleService current = instance;
        if (current != null) {
            return current;
        }

        synchronized (WorldLifecycleService.class) {
            if (instance != null) {
                return instance;
            }

            CapabilitySnapshot capabilities = CapabilitySnapshot.probe();
            instance = new WorldLifecycleService(capabilities);
            IrisLogging.info("WorldLifecycle capabilities: %s", capabilities.describe());
            return instance;
        }
    }

    public CapabilitySnapshot capabilities() {
        return capabilities;
    }

    /** Creates the world once the bound native binding confirms it can generate an Iris generator's dimension. */
    public static CompletableFuture<World> createWorldAsync(WorldCreator c) {
        return createWorldAsync(c, WorldLifecycleRequest.fromCreator(c, false, false, WorldLifecycleCaller.CREATE));
    }

    public static CompletableFuture<World> createWorldAsync(WorldCreator c, WorldLifecycleRequest request) {
        INMSBinding binding = INMS.get();
        return FutureCompletion.start(() -> {
            validateDimensionTypes(binding, c);
            return get().create(request);
        });
    }

    private static void validateDimensionTypes(INMSBinding binding, WorldCreator c) {
        if (!(c.generator() instanceof PlatformChunkGenerator generator)) {
            return;
        }
        if (!binding.supportsIrisWorldGeneration()) {
            throw new IllegalStateException("Iris world '" + c.name() + "' cannot be created with limited NMS binding "
                    + binding.getClass().getSimpleName()
                    + "; set general.disableNMS=false and use a supported Minecraft server runtime (26.1.2, 26.2 or 26.3)");
        }
        if (binding.missingDimensionTypes(generator.getTarget().getDimension().getDimensionTypeKey())) {
            throw new IllegalStateException("Missing dimension types to create world");
        }
    }

    public CompletableFuture<World> create(WorldLifecycleRequest request) {
        WorldLifecycleBackend backend;
        try {
            RuntimeInjection.installIfDeferred(new NmsRuntimeInjectionTarget());
            if (request.callerKind() == WorldLifecycleCaller.FORCED_STUDIO) {
                IrisServices.get(LoadedDatapackRuntime.class).requireWorldCreationReady(true);
            } else {
                IrisServices.get(LoadedDatapackRuntime.class).requireWorldCreationReady(false);
            }
            backend = selectCreateBackend(request);
        } catch (Throwable e) {
            IrisLogging.reportError("WorldLifecycle create backend selection failed for world=\"" + request.worldName()
                    + "\", caller=" + request.callerKind().name().toLowerCase() + ".", e);
            return CompletableFuture.failedFuture(e);
        }
        IrisLogging.info("WorldLifecycle create: world=%s, caller=%s, backend=%s",
                request.worldName(),
                request.callerKind().name().toLowerCase(),
                backend.backendName());
        return backend.create(request).whenComplete((world, throwable) -> {
            if (throwable != null) {
                Throwable cause = WorldLifecycleSupport.unwrap(throwable);
                IrisLogging.reportError("WorldLifecycle create failed: world=\"" + request.worldName()
                        + "\", caller=" + request.callerKind().name().toLowerCase()
                        + ", backend=" + backend.backendName()
                        + ", family=" + capabilities.serverFamily().id() + ".", cause);
                return;
            }
            if (world != null) {
                worldBackendByKey.put(WorldIdentity.serialize(world), backend.backendName());
            }
        });
    }

    public World createBlocking(WorldLifecycleRequest request) {
        try {
            return create(request).join();
        } catch (CompletionException e) {
            throw new IllegalStateException(WorldLifecycleSupport.unwrap(e));
        }
    }

    public CompletableFuture<Boolean> unloadAsync(World world, boolean save) {
        World requiredWorld = Objects.requireNonNull(world, "world");
        return guardUnloadCompletion(requiredWorld.getName(), unloadSettledAsync(requiredWorld, save));
    }

    public CompletableFuture<Boolean> unloadSettledAsync(World world, boolean save) {
        World requiredWorld = Objects.requireNonNull(world, "world");
        String worldIdentity = WorldIdentity.serialize(requiredWorld);
        String worldName = requiredWorld.getName();
        WorldLifecycleBackend backend = selectUnloadBackend(worldIdentity);
        IrisLogging.info("WorldLifecycle unload: world=%s, backend=%s",
                worldName,
                backend.backendName());

        WorldUnloadBoundaryRegistry.Boundary rawBoundary;
        try {
            rawBoundary = WorldUnloadBoundaryRegistry.begin(worldIdentity);
        } catch (Throwable e) {
            return CompletableFuture.failedFuture(e);
        }

        CompletableFuture<Boolean> unloadFuture = FutureCompletion.start(() -> {
            CompletableFuture<Boolean> unloading = backend.unloadAsync(requiredWorld, save);
            if (unloading == null) {
                throw new IllegalStateException("World lifecycle backend returned no unload completion future.");
            }
            return unloading;
        });
        unloadFuture.whenComplete((unloaded, throwable) ->
                WorldUnloadBoundaryRegistry.complete(rawBoundary, unloaded, throwable));

        return unloadFuture.whenComplete((unloaded, throwable) -> {
            if (throwable != null) {
                Throwable cause = WorldLifecycleSupport.unwrap(throwable);
                IrisLogging.reportError("WorldLifecycle unload failed: world=\"" + worldName
                        + "\", backend=" + backend.backendName()
                        + ", family=" + capabilities.serverFamily().id() + ".", cause);
                return;
            }
            if (Boolean.TRUE.equals(unloaded)) {
                worldBackendByKey.remove(worldIdentity, backend.backendName());
            }
        }).copy();
    }

    private CompletableFuture<Boolean> guardUnloadCompletion(
            String worldName,
            CompletableFuture<Boolean> unloadFuture
    ) {
        CompletableFuture<Boolean> guarded = new CompletableFuture<>();
        unloadFuture.whenComplete((unloaded, throwable) -> {
            if (throwable == null) {
                guarded.complete(Boolean.TRUE.equals(unloaded));
            } else {
                guarded.completeExceptionally(WorldLifecycleSupport.unwrap(throwable));
            }
        });
        if (!guarded.isDone()) {
            CompletableFuture.delayedExecutor(UNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS).execute(() -> {
                TimeoutException timeout = new TimeoutException(
                        "World unload did not settle within " + UNLOAD_TIMEOUT_SECONDS + " seconds for \""
                                + worldName + "\".");
                if (!guarded.completeExceptionally(timeout) || serverShutdown.isStopping()) {
                    return;
                }
                IrisServices.get(ServerRestart.class).restart("World unload timed out for \"" + worldName + "\".");
            });
        }
        return guarded;
    }

    public boolean unload(World world, boolean save) {
        if (Scheduler.isPrimaryThread() || (Scheduler.isFolia() && WorldLifecycleSupport.isGlobalTickThread(capabilities))) {
            throw new IllegalStateException("WorldLifecycle unload cannot block the primary/global tick thread; use unloadAsync instead.");
        }

        try {
            return Boolean.TRUE.equals(unloadAsync(world, save).join());
        } catch (CompletionException e) {
            Throwable cause = WorldLifecycleSupport.unwrap(e);
            throw FailurePropagation.unchecked(cause, IllegalStateException::new);
        }
    }

    public String backendNameForWorld(NamespacedKey worldKey) {
        return selectUnloadBackend(worldKey.toString()).backendName();
    }

    WorldLifecycleBackend selectCreateBackend(WorldLifecycleRequest request) {
        if (worldsProviderBackend.supports(request, capabilities)) {
            return worldsProviderBackend;
        }

        if (capabilities.regionizedRuntime()
                || capabilities.serverFamily() == ServerFamily.FOLIA
                || (request.studio() && capabilities.serverFamily().isPaperLike())) {
            if (!paperLikeRuntimeBackend.supports(request, capabilities)) {
                throw new IllegalStateException("World lifecycle backend paper_like_runtime is unavailable for runtime create on "
                        + capabilities.serverFamily().id() + ": " + capabilities.paperLikeResolution());
            }
            return paperLikeRuntimeBackend;
        }

        for (WorldLifecycleBackend backend : backends) {
            if (backend.supports(request, capabilities)) {
                return backend;
            }
        }

        throw new IllegalStateException("No world lifecycle backend supports request for \"" + request.worldName() + "\".");
    }

    WorldLifecycleBackend selectUnloadBackend(String worldIdentity) {
        String backendName = worldBackendByKey.get(worldIdentity);
        if (backendName == null) {
            return bukkitPublicBackend;
        }

        for (WorldLifecycleBackend backend : backends) {
            if (backend.backendName().equals(backendName)) {
                return backend;
            }
        }

        return bukkitPublicBackend;
    }

    void rememberBackend(NamespacedKey worldKey, String backendName) {
        worldBackendByKey.put(worldKey.toString(), backendName);
    }
}
