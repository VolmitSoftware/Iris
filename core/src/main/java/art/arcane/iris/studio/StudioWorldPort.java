package art.arcane.iris.studio;

import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The server's own actions on the worlds behind a studio. {@link StudioOpenCoordinator} decides when each one runs;
 * an implementation only performs it on its platform.
 */
public interface StudioWorldPort {
    boolean isInstalledDimension(String dimensionKey);

    NativeWorld createWorld(StudioWorldCreation creation) throws Exception;

    Optional<PlatformChunkGenerator> generatorOf(NativeWorld world);

    /** Completes once the native structure state is active and the generator has left its entry bootstrap. */
    CompletableFuture<Void> finishEntryBootstrap(NativeWorld world, PlatformChunkGenerator generator);

    /** Leaves the native entry bootstrap after a failed open, adding any failure of its own to {@code failure}. */
    void abandonEntryBootstrap(NativeWorld world, Throwable failure);

    CompletableFuture<Boolean> applyStudioRules(NativeWorld world);

    void prepareGenerator(NativeWorld world);

    Optional<StudioEntryPoint> resolveEntry(NativeWorld world, PlatformChunkGenerator generator);

    Optional<PlayerIdentity> findOnlinePlayer(String playerName);

    CompletableFuture<Boolean> teleport(UUID playerId, NativeWorld world, StudioEntryPoint entry, StudioArrival arrival);

    String logicalWorldName(IrisWorld target);

    Optional<NativeWorld> loadedWorld(String worldName);

    CompletableFuture<Boolean> evacuate(NativeWorld world);

    void beginCloseMaintenance(NativeWorld world);

    void endCloseMaintenance(NativeWorld world);

    CompletableFuture<Boolean> unload(NativeWorld world);

    /** The storage folder of an Iris-managed world; throws {@link IllegalArgumentException} for any other name. */
    File managedStorageRoot(String worldName);

    Path levelRoot();
}
