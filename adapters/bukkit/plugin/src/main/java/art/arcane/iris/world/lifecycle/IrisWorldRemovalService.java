package art.arcane.iris.world.lifecycle;

import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.world.WorldRemovalPathPolicy;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.IrisLogging;
import org.bukkit.World;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class IrisWorldRemovalService {
    private static final long PHASE_TIMEOUT_SECONDS = 120L;
    private static final IrisWorldRemovalService INSTANCE = new IrisWorldRemovalService(
            LifecycleOperationCoordinator.get(),
            new BukkitWorldRemovalBackend(ForkJoinPool.commonPool())
    );

    private final LifecycleOperationCoordinator coordinator;
    private final RemovalBackend backend;
    private final long phaseTimeoutMillis;
    private final Consumer<String> restartRequester;

    IrisWorldRemovalService(LifecycleOperationCoordinator coordinator, RemovalBackend backend) {
        this(coordinator, new ServiceOptions(
                backend,
                TimeUnit.SECONDS.toMillis(PHASE_TIMEOUT_SECONDS),
                reason -> IrisServices.get(ServerRestart.class).restart(reason)
        ));
    }

    IrisWorldRemovalService(LifecycleOperationCoordinator coordinator, ServiceOptions options) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        ServiceOptions requiredOptions = Objects.requireNonNull(options, "options");
        backend = requiredOptions.backend();
        phaseTimeoutMillis = requiredOptions.phaseTimeoutMillis();
        restartRequester = requiredOptions.restartRequester();
    }

    public static IrisWorldRemovalService get() {
        return INSTANCE;
    }

    public CompletableFuture<RemovalResult> remove(String worldIdentifier, boolean deleteFiles) {
        String operationTarget = normalizeOperationTarget(worldIdentifier);
        if (operationTarget == null) {
            return CompletableFuture.completedFuture(RemovalResult.failure(
                    RemovalStatus.INVALID_IDENTIFIER,
                    worldIdentifier,
                    null,
                    new IllegalArgumentException("World identifier cannot be empty.")
            ));
        }

        LifecycleOperationCoordinator.Lease lease;
        try {
            lease = coordinator.acquire(
                    LifecycleOperationCoordinator.Domain.WORLD_MUTATION,
                    LifecycleOperationCoordinator.OperationKind.WORLD_REMOVE,
                    operationTarget
            );
        } catch (LifecycleOperationCoordinator.BusyException exception) {
            return CompletableFuture.completedFuture(RemovalResult.busy(worldIdentifier, exception.currentOperation()));
        } catch (Throwable failure) {
            return CompletableFuture.completedFuture(RemovalResult.failure(
                    RemovalStatus.INTERNAL_FAILURE,
                    worldIdentifier,
                    null,
                    failure
            ));
        }

        CompletableFuture<RemovalResult> operation;
        try {
            WorldRemovalPathPolicy.Target target = backend.resolveTarget(operationTarget);
            operation = execute(target, deleteFiles, new AtomicBoolean(false));
        } catch (WorldRemovalPathPolicy.Rejection rejection) {
            operation = CompletableFuture.completedFuture(RemovalResult.failure(
                    mapRejection(rejection.reason()),
                    worldIdentifier,
                    null,
                    rejection
            ));
        } catch (Throwable failure) {
            operation = CompletableFuture.completedFuture(RemovalResult.failure(
                    RemovalStatus.RESOLUTION_FAILED,
                    worldIdentifier,
                    null,
                    failure
            ));
        }

        CompletableFuture<RemovalResult> result = new CompletableFuture<>();
        operation.whenComplete((removalResult, throwable) -> completeAndRelease(
                result,
                lease,
                worldIdentifier,
                removalResult,
                throwable
        ));
        return result;
    }

    private CompletableFuture<RemovalResult> execute(
            WorldRemovalPathPolicy.Target target,
            boolean deleteFiles,
            AtomicBoolean terminal
    ) {
        return phase(RemovalStatus.RESOLUTION_FAILED, () -> backend.resolve(target), terminal)
                .thenCompose(resolvedWorld -> validateResolvedWorld(resolvedWorld))
                .thenCompose(resolvedWorld -> runWithMaintenance(resolvedWorld, deleteFiles, terminal))
                .exceptionally(throwable -> failureResult(target, throwable));
    }

    private CompletableFuture<RemovalResult> runWithMaintenance(
            ResolvedWorld resolved,
            boolean deleteFiles,
            AtomicBoolean terminal
    ) {
        // Maintenance that forbids mantle stages refuses every chunk, and Folia treats a refused chunk as a chunk
        // system failure, so it starts only once no player is left to request one.
        AtomicBoolean maintenanceEntered = new AtomicBoolean(false);
        CompletableFuture<RemovalResult> operation = phase(
                RemovalStatus.TELEPORT_FAILED,
                () -> backend.evacuatePlayers(resolved).thenApply(ignored -> resolved),
                terminal
        )
                .thenCompose(activeWorld -> phase(
                        RemovalStatus.RESOLUTION_FAILED,
                        () -> {
                            CompletableFuture<Void> begun = backend.beginMaintenance(activeWorld);
                            maintenanceEntered.set(true);
                            return begun.thenApply(ignored -> activeWorld);
                        },
                        terminal
                ))
                .thenCompose(activeWorld -> phase(
                        RemovalStatus.UNLOAD_FAILED,
                        () -> backend.unloadWorld(activeWorld)
                                .thenApply(unloaded -> requireUnloaded(activeWorld, unloaded)),
                        terminal
                ))
                .thenCompose(activeWorld -> phase(
                        RemovalStatus.GENERATOR_CLOSE_FAILED,
                        () -> backend.closeGenerator(activeWorld)
                                .thenApply(ignored -> activeWorld),
                        terminal
                ))
                .thenCompose(activeWorld -> phase(
                        RemovalStatus.CONFIGURATION_FAILED,
                        () -> backend.unregister(activeWorld.target(), terminal::get),
                        terminal
                ).thenCompose(configuration -> {
                    if (configuration.failure() != null) {
                        return CompletableFuture.completedFuture(RemovalResult.partialFailure(
                                RemovalStatus.CONFIGURATION_FAILED,
                                activeWorld.target(),
                                null,
                                configuration.changed(),
                                false,
                                configuration.failure()
                        ));
                    }
                    return unregisterRegistryAndFinish(
                            activeWorld,
                            configuration.changed(),
                            deleteFiles,
                            terminal
                    );
                }));

        return operation.handle((result, throwable) -> endMaintenance(resolved, maintenanceEntered.get())
                .handle((ignored, cleanupFailure) -> {
                    if (cleanupFailure != null) {
                        Throwable unwrappedCleanup = unwrap(cleanupFailure);
                        if (throwable != null) {
                            Throwable original = unwrap(throwable);
                            original.addSuppressed(unwrappedCleanup);
                            throw new CompletionException(original);
                        }
                        throw new CompletionException(unwrappedCleanup);
                    }
                    if (throwable != null) {
                        throw new CompletionException(unwrap(throwable));
                    }
                    return result;
                })).thenCompose(result -> result);
    }

    private CompletableFuture<Void> endMaintenance(ResolvedWorld resolved, boolean entered) {
        return entered ? backend.endMaintenance(resolved) : CompletableFuture.completedFuture(null);
    }

    private CompletableFuture<ResolvedWorld> validateResolvedWorld(ResolvedWorld resolvedWorld) {
        if (!resolvedWorld.managed()) {
            return CompletableFuture.failedFuture(new RemovalFailure(
                    RemovalStatus.NOT_FOUND,
                    new IllegalStateException("No Iris-managed world was found for "
                            + resolvedWorld.target().worldKey() + ".")
            ));
        }
        if (resolvedWorld.loadedWorld() != null && resolvedWorld.generator() == null) {
            return CompletableFuture.failedFuture(new RemovalFailure(
                    RemovalStatus.NOT_IRIS_WORLD,
                    new IllegalStateException("Loaded world " + resolvedWorld.target().worldKey()
                            + " is not using an Iris generator.")
            ));
        }
        if (resolvedWorld.conflictingConfiguration()) {
            return CompletableFuture.failedFuture(new RemovalFailure(
                    RemovalStatus.NOT_IRIS_WORLD,
                    new IllegalStateException("bukkit.yml assigns a non-Iris generator to "
                            + resolvedWorld.target().logicalName() + ".")
            ));
        }
        return CompletableFuture.completedFuture(resolvedWorld);
    }

    private CompletableFuture<RemovalResult> unregisterRegistryAndFinish(
            ResolvedWorld resolvedWorld,
            boolean configurationChanged,
            boolean deleteFiles,
            AtomicBoolean terminal
    ) {
        return phase(
                RemovalStatus.REGISTRY_FAILED,
                () -> backend.unregisterRegistry(resolvedWorld.target(), terminal::get),
                terminal
        ).handle((registryChanged, throwable) -> {
            if (throwable == null) {
                return finishRemoval(
                        resolvedWorld,
                        configurationChanged,
                        registryChanged,
                        deleteFiles,
                        terminal
                );
            }

            Throwable failure = unwrap(throwable);
            RemovalStatus status = RemovalStatus.INTERNAL_FAILURE;
            Throwable cause = failure;
            if (failure instanceof RemovalFailure removalFailure) {
                status = removalFailure.status();
                cause = removalFailure.getCause();
            }
            return CompletableFuture.completedFuture(RemovalResult.partialFailure(
                    status,
                    resolvedWorld.target(),
                    null,
                    configurationChanged,
                    false,
                    cause
            ));
        }).thenCompose(result -> result);
    }

    private ResolvedWorld requireUnloaded(ResolvedWorld resolvedWorld, Boolean unloaded) {
        if (!Boolean.TRUE.equals(unloaded)) {
            throw new RemovalFailure(
                    RemovalStatus.UNLOAD_FAILED,
                    new IllegalStateException("World lifecycle backend refused to unload "
                            + resolvedWorld.target().worldKey() + ".")
            );
        }
        return resolvedWorld;
    }

    private CompletableFuture<RemovalResult> finishRemoval(
            ResolvedWorld resolvedWorld,
            boolean configurationChanged,
            boolean registryChanged,
            boolean deleteFiles,
            AtomicBoolean terminal
    ) {
        WorldRemovalPathPolicy.Target target = resolvedWorld.target();
        if (!deleteFiles) {
            return CompletableFuture.completedFuture(RemovalResult.success(
                    RemovalStatus.UNREGISTERED,
                    target,
                    null,
                    configurationChanged,
                    registryChanged
            ));
        }

        return phase(
                RemovalStatus.QUARANTINE_FAILED,
                () -> backend.delete(target, terminal::get),
                terminal
        )
                .handle((disposition, throwable) -> {
                    if (throwable == null) {
                        return RemovalResult.success(
                                disposition.queued() ? RemovalStatus.DELETE_QUEUED : RemovalStatus.DELETED,
                                target,
                                disposition.quarantineDirectory(),
                                configurationChanged,
                                registryChanged
                        );
                    }

                    Throwable failure = unwrap(throwable);
                    if (failure instanceof RemovalFailure removalFailure) {
                        return RemovalResult.partialFailure(
                                removalFailure.status(),
                                target,
                                removalFailure.quarantineDirectory(),
                                configurationChanged,
                                registryChanged,
                                removalFailure.getCause()
                        );
                    }
                    return RemovalResult.partialFailure(
                            RemovalStatus.INTERNAL_FAILURE,
                            target,
                            null,
                            configurationChanged,
                            registryChanged,
                            failure
                    );
                });
    }

    private <T> CompletableFuture<T> phase(
            RemovalStatus failureStatus,
            Supplier<CompletableFuture<T>> operation,
            AtomicBoolean terminal
    ) {
        if (terminal.get()) {
            return CompletableFuture.failedFuture(wrapFailure(
                    failureStatus,
                    new TimeoutException("World removal already crossed its terminal timeout boundary.")
            ));
        }

        CompletableFuture<T> future;
        try {
            future = Objects.requireNonNull(operation.get(), "Removal phase returned no completion future.");
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(wrapFailure(failureStatus, failure));
        }
        CompletableFuture<T> guarded = new CompletableFuture<>();
        AtomicBoolean settled = new AtomicBoolean(false);
        future.whenComplete((value, throwable) -> {
            if (!settled.compareAndSet(false, true)) {
                return;
            }
            if (throwable == null) {
                guarded.complete(value);
            } else {
                guarded.completeExceptionally(unwrap(throwable));
            }
        });
        CompletableFuture.delayedExecutor(phaseTimeoutMillis, TimeUnit.MILLISECONDS).execute(() -> {
            if (!settled.compareAndSet(false, true)) {
                return;
            }

            terminal.set(true);
            String phaseName = failureStatus.name().toLowerCase();
            String restartReason = "World removal timed out during " + phaseName + ".";
            TimeoutException timeout = new TimeoutException("World removal phase "
                    + phaseName + " did not settle within " + phaseTimeoutMillis + " milliseconds.");
            try {
                restartRequester.accept(restartReason);
            } catch (Throwable restartFailure) {
                timeout.addSuppressed(restartFailure);
            }
            if (coordinator.active(LifecycleOperationCoordinator.Domain.SERVER_LIFECYCLE).isEmpty()) {
                coordinator.quiesceForRestart(() -> IrisLogging.error(
                        restartReason + " Automatic restart dispatch failed; restart the server manually."));
            }
            try {
                future.cancel(false);
            } catch (Throwable cancellationFailure) {
                timeout.addSuppressed(cancellationFailure);
            }
            guarded.completeExceptionally(timeout);
        });
        return guarded.handle((value, throwable) -> {
            if (throwable != null) {
                throw wrapFailure(failureStatus, throwable);
            }
            return value;
        });
    }

    private RemovalResult failureResult(WorldRemovalPathPolicy.Target target, Throwable throwable) {
        Throwable failure = unwrap(throwable);
        if (failure instanceof RemovalFailure removalFailure) {
            return RemovalResult.failure(
                    removalFailure.status(),
                    target.requestedIdentifier(),
                    target,
                    removalFailure.getCause()
            );
        }
        return RemovalResult.failure(
                RemovalStatus.INTERNAL_FAILURE,
                target.requestedIdentifier(),
                target,
                failure
        );
    }

    private RemovalFailure wrapFailure(RemovalStatus status, Throwable throwable) {
        Throwable failure = unwrap(throwable);
        if (failure instanceof RemovalFailure removalFailure) {
            return removalFailure;
        }
        if (failure instanceof WorldRemovalPathPolicy.Rejection rejection) {
            return new RemovalFailure(mapRejection(rejection.reason()), rejection);
        }
        return new RemovalFailure(status, failure);
    }

    private void completeAndRelease(
            CompletableFuture<RemovalResult> destination,
            LifecycleOperationCoordinator.Lease lease,
            String worldIdentifier,
            RemovalResult removalResult,
            Throwable throwable
    ) {
        RemovalResult completedResult = removalResult;
        if (throwable != null) {
            completedResult = RemovalResult.failure(
                    RemovalStatus.INTERNAL_FAILURE,
                    worldIdentifier,
                    null,
                    unwrap(throwable)
            );
        }
        try {
            lease.close();
        } catch (Throwable releaseFailure) {
            Throwable existingFailure = completedResult == null ? null : completedResult.failure();
            if (existingFailure != null) {
                releaseFailure.addSuppressed(existingFailure);
            }
            completedResult = RemovalResult.failure(
                    RemovalStatus.INTERNAL_FAILURE,
                    worldIdentifier,
                    completedResult == null ? null : completedResult.target(),
                    releaseFailure
            );
        }
        destination.complete(completedResult);
    }

    private static String normalizeOperationTarget(String worldIdentifier) {
        if (worldIdentifier == null || worldIdentifier.isBlank()) {
            return null;
        }
        return worldIdentifier.trim();
    }

    private static RemovalStatus mapRejection(WorldRemovalPathPolicy.RejectionReason reason) {
        return switch (reason) {
            case INVALID_IDENTIFIER -> RemovalStatus.INVALID_IDENTIFIER;
            case CONFIGURED_MAIN_WORLD, MINECRAFT_NAMESPACE -> RemovalStatus.PROTECTED_WORLD;
            case NOT_IRIS_NAMESPACE -> RemovalStatus.NOT_IRIS_WORLD;
            case OUTSIDE_STORAGE_ROOT, SYMBOLIC_LINK -> RemovalStatus.UNSAFE_PATH;
        };
    }

    static Throwable unwrap(Throwable throwable) {
        Throwable current = throwable;
        while (!(current instanceof RemovalFailure)
                && (current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    record ServiceOptions(
            RemovalBackend backend,
            long phaseTimeoutMillis,
            Consumer<String> restartRequester
    ) {
        ServiceOptions {
            Objects.requireNonNull(backend, "backend");
            if (phaseTimeoutMillis < 1L) {
                throw new IllegalArgumentException("phaseTimeoutMillis must be positive");
            }
            Objects.requireNonNull(restartRequester, "restartRequester");
        }
    }

    interface RemovalBackend {
        WorldRemovalPathPolicy.Target resolveTarget(String identifier);

        CompletableFuture<ResolvedWorld> resolve(WorldRemovalPathPolicy.Target target);

        CompletableFuture<Void> evacuatePlayers(ResolvedWorld resolvedWorld);

        CompletableFuture<Void> beginMaintenance(ResolvedWorld resolvedWorld);

        CompletableFuture<Void> endMaintenance(ResolvedWorld resolvedWorld);

        CompletableFuture<Void> closeGenerator(ResolvedWorld resolvedWorld);

        CompletableFuture<Boolean> unloadWorld(ResolvedWorld resolvedWorld);

        CompletableFuture<ConfigurationDisposition> unregister(
                WorldRemovalPathPolicy.Target target,
                BooleanSupplier terminal
        );

        CompletableFuture<Boolean> unregisterRegistry(
                WorldRemovalPathPolicy.Target target,
                BooleanSupplier terminal
        );

        CompletableFuture<DeleteDisposition> delete(
                WorldRemovalPathPolicy.Target target,
                BooleanSupplier terminal
        );
    }

    record ResolvedWorld(
            WorldRemovalPathPolicy.Target target,
            World loadedWorld,
            PlatformChunkGenerator generator,
            boolean configurationManaged,
            boolean conflictingConfiguration,
            boolean registryManaged,
            boolean directoryPresent
    ) {
        ResolvedWorld {
            Objects.requireNonNull(target, "target");
        }

        boolean managed() {
            return loadedWorld != null || configurationManaged || registryManaged || directoryPresent;
        }
    }

    record DeleteDisposition(boolean queued, Path quarantineDirectory) {
    }

    record ConfigurationDisposition(boolean changed, Throwable failure) {
    }

    public enum RemovalStatus {
        UNREGISTERED,
        DELETED,
        DELETE_QUEUED,
        BUSY,
        INVALID_IDENTIFIER,
        PROTECTED_WORLD,
        NOT_IRIS_WORLD,
        UNSAFE_PATH,
        NOT_FOUND,
        RESOLUTION_FAILED,
        TELEPORT_FAILED,
        GENERATOR_CLOSE_FAILED,
        UNLOAD_FAILED,
        CONFIGURATION_FAILED,
        REGISTRY_FAILED,
        QUARANTINE_FAILED,
        DELETE_FAILED,
        INTERNAL_FAILURE
    }

    public record RemovalResult(
            RemovalStatus status,
            String requestedIdentifier,
            WorldRemovalPathPolicy.Target target,
            Path quarantineDirectory,
            boolean configurationChanged,
            boolean registryChanged,
            LifecycleOperationCoordinator.ActiveOperation blockingOperation,
            Throwable failure
    ) {
        public RemovalResult {
            Objects.requireNonNull(status, "status");
        }

        static RemovalResult success(
                RemovalStatus status,
                WorldRemovalPathPolicy.Target target,
                Path quarantineDirectory,
                boolean configurationChanged,
                boolean registryChanged
        ) {
            if (status != RemovalStatus.UNREGISTERED
                    && status != RemovalStatus.DELETED
                    && status != RemovalStatus.DELETE_QUEUED) {
                throw new IllegalArgumentException("Not a successful removal status: " + status);
            }
            return new RemovalResult(
                    status,
                    target.requestedIdentifier(),
                    target,
                    quarantineDirectory,
                    configurationChanged,
                    registryChanged,
                    null,
                    null
            );
        }

        static RemovalResult busy(
                String requestedIdentifier,
                LifecycleOperationCoordinator.ActiveOperation blockingOperation
        ) {
            return new RemovalResult(
                    RemovalStatus.BUSY,
                    requestedIdentifier,
                    null,
                    null,
                    false,
                    false,
                    Objects.requireNonNull(blockingOperation, "blockingOperation"),
                    null
            );
        }

        static RemovalResult failure(
                RemovalStatus status,
                String requestedIdentifier,
                WorldRemovalPathPolicy.Target target,
                Throwable failure
        ) {
            return new RemovalResult(
                    status,
                    requestedIdentifier,
                    target,
                    null,
                    false,
                    false,
                    null,
                    Objects.requireNonNull(failure, "failure")
            );
        }

        public boolean succeeded() {
            return status == RemovalStatus.UNREGISTERED
                    || status == RemovalStatus.DELETED
                    || status == RemovalStatus.DELETE_QUEUED;
        }

        public boolean deletionDeferred() {
            return status == RemovalStatus.DELETE_QUEUED;
        }

        public boolean busy() {
            return status == RemovalStatus.BUSY;
        }

        static RemovalResult partialFailure(
                RemovalStatus status,
                WorldRemovalPathPolicy.Target target,
                Path quarantineDirectory,
                boolean configurationChanged,
                boolean registryChanged,
                Throwable failure
        ) {
            return new RemovalResult(
                    status,
                    target.requestedIdentifier(),
                    target,
                    quarantineDirectory,
                    configurationChanged,
                    registryChanged,
                    null,
                    Objects.requireNonNull(failure, "failure")
            );
        }
    }
}
