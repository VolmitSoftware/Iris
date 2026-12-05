package art.arcane.iris.studio;

import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.studio.FakeStudioWorlds.FakeRuntime;
import art.arcane.iris.studio.StudioOpenCoordinator.StudioCloseResult;
import art.arcane.iris.studio.StudioOpenCoordinator.StudioOpenRequest;
import art.arcane.iris.studio.StudioOpenCoordinator.StudioOpenResult;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.testsupport.LogCapture;
import art.arcane.iris.testsupport.RegisteredService;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.exceptions.IrisException;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class StudioOpenCoordinatorTest {
    private static final PlayerIdentity BUILDER = new PlayerIdentity(UUID.fromString("00000000-0000-0000-0000-00000000b11d"), "Builder");
    private static final long SEED = 1337L;

    @Rule
    public final TemporaryFolder folders = new TemporaryFolder();
    @Rule
    public final LogCapture logs = LogCapture.install();

    private final ImmediateServerThread serverThread = new ImmediateServerThread();
    private final RecordingDeletionQueue deletionQueue = new RecordingDeletionQueue();
    private final List<String> stages = new ArrayList<>();
    private final List<NativeWorld> finishedWorlds = new ArrayList<>();
    private FakeStudioWorlds server;
    private StudioOpenCoordinator coordinator;
    private RecordedLifecycle lifecycle;
    private RegisteredService<WorldDeletionQueue> registeredQueue;
    private String worldName;

    @Before
    public void openServer() throws IOException {
        server = new FakeStudioWorlds(folders.newFolder("level").toPath(), folders.newFolder("storage").toPath());
        coordinator = new StudioOpenCoordinator(server, Runnable::run, Runnable::run, serverThread);
        lifecycle = new RecordedLifecycle();
        registeredQueue = RegisteredService.of(WorldDeletionQueue.class, deletionQueue);
        worldName = "iris-" + UUID.randomUUID();
    }

    @After
    public void closeServer() {
        registeredQueue.close();
        lifecycle.close();
    }

    @Test
    public void standardOpenRunsEveryStepInOrderAndBringsThePlayerToTheEntry() {
        server.onlinePlayer = BUILDER;

        StudioOpenResult result = coordinator.open(request(StudioOpenKind.STANDARD, null, false)).join();

        assertEquals(List.of(
                "find dimension overworld",
                "create world",
                "finish entry bootstrap",
                "apply studio rules",
                "prepare generator",
                "resolve entry",
                "teleport " + BUILDER.id() + " to " + worldName + " as SPECTATOR"), server.steps);
        assertEquals(List.of(
                "resolve_dimension", "prepare_world_pack", "install_datapacks", "create_world", "apply_world_rules",
                "prepare_generator", "prepare_structure_rings", "prepare_generation_caches", "teleport_player",
                "finalize_open"), stages);
        assertEquals(worldName, result.world().name());
        assertSame(FakeStudioWorlds.ENTRY, result.entry());
        assertEquals(List.of(result.world()), finishedWorlds);
        assertEquals("the finalizer runs on the server thread", 1, serverThread.serverThreadHops);
        assertEquals(1, server.runtime.initialEntriesCompleted);
        assertEquals(SEED, server.creations.getFirst().seed());
    }

    @Test
    public void jigsawOpenLeavesTheGeneratorAndThePlayerAloneAndAdoptsTheWorldIntoItsProject() throws IOException {
        IrisProject project = new IrisProject(folders.newFolder("jigsaw-pack"));
        serverThread.primaryThread = true;

        coordinator.open(request(StudioOpenKind.JIGSAW, project, false)).join();

        assertEquals(List.of("find dimension overworld", "create world", "finish entry bootstrap", "apply studio rules",
                "resolve entry"), server.steps);
        assertSame(server.runtime, project.getActiveProvider());
        assertEquals(StudioOpenKind.JIGSAW, project.getActiveOpenKind());
        assertEquals("already on the server thread", 0, serverThread.serverThreadHops);
        assertEquals(1, finishedWorlds.size());
    }

    @Test
    public void anUnknownDimensionFailsBeforeAnyWorldIsCreated() {
        StudioOpenRequest unknown = new StudioOpenRequest("missing", null, null, SEED, worldName, null,
                StudioOpenKind.STANDARD, false, progress -> stages.add(progress.stage()), finishedWorlds::add, 1L);

        CompletionException failure = assertThrows(CompletionException.class, () -> coordinator.open(unknown).join());

        assertTrue(failure.getCause() instanceof IrisException);
        assertEquals(List.of("find dimension missing"), server.steps);
        assertTrue(finishedWorlds.isEmpty());
        assertTrue(logs.reported("Studio open failed for world", failure.getCause()));
    }

    @Test
    public void anOfflinePlayerRollsTheNewWorldBack() {
        CompletionException failure = assertThrows(CompletionException.class,
                () -> coordinator.open(request(StudioOpenKind.STANDARD, null, false)).join());

        assertEquals("Player \"Builder\" is not online.", failure.getCause().getMessage());
        assertEquals(List.of(
                "find dimension overworld",
                "create world",
                "finish entry bootstrap",
                "apply studio rules",
                "prepare generator",
                "resolve entry",
                "abandon entry bootstrap",
                "evacuate " + worldName,
                "begin maintenance " + worldName,
                "quiesce studio updates",
                "unload " + worldName,
                "close generator",
                "end maintenance " + worldName), server.steps);
        assertTrue(server.loaded.isEmpty());
        assertEquals(1, server.runtime.initialEntriesCompleted);
        assertTrue(finishedWorlds.isEmpty());
        assertTrue(lifecycle.heldTargets().isEmpty());
    }

    @Test
    public void aRefusedTeleportRollsTheNewWorldBack() {
        server.onlinePlayer = BUILDER;
        server.teleportSucceeds = false;

        CompletionException failure = assertThrows(CompletionException.class,
                () -> coordinator.open(request(StudioOpenKind.STANDARD, null, false)).join());

        assertEquals("Studio teleport did not complete successfully.", failure.getCause().getMessage());
        assertTrue(server.loaded.isEmpty());
    }

    @Test
    public void aRetainedFailedOpenKeepsItsWorldForInspection() throws IOException {
        IrisProject project = new IrisProject(folders.newFolder("retained-pack"));
        server.resolvesEntry = false;

        CompletionException failure = assertThrows(CompletionException.class,
                () -> coordinator.open(request(StudioOpenKind.JIGSAW, project, true)).join());

        assertEquals("Studio entry anchor could not be resolved.", failure.getCause().getMessage());
        assertTrue(server.loaded.containsKey(worldName));
        assertFalse(server.steps.contains("evacuate " + worldName));
        assertNull(project.getActiveProvider());
    }

    @Test
    public void aWorldWithoutAGeneratorIsQueuedForDeletionWhenTheServerIsRestarting() {
        server.createsGenerator = false;
        lifecycle.restartUnderWay();

        CompletionException failure = assertThrows(CompletionException.class,
                () -> coordinator.open(request(StudioOpenKind.JIGSAW, null, false)).join());

        assertTrue(failure.getCause().getMessage().startsWith("Studio runtime provider is unavailable"));
        assertEquals(List.of(worldName), deletionQueue.queuedFamilies);
        assertTrue("the restart deletes the world, so it is not torn down live", server.loaded.containsKey(worldName));
        assertEquals("cleanup", stages.getLast());
    }

    @Test
    public void aWorldThatNeverWasCreatedNeedsNoCleanupAcrossARestart() {
        server.creationFailure = new IllegalStateException("datapacks refused");
        lifecycle.restartUnderWay();

        CompletionException failure = assertThrows(CompletionException.class,
                () -> coordinator.open(request(StudioOpenKind.JIGSAW, null, false)).join());

        assertSame(server.creationFailure, failure.getCause());
        assertTrue(deletionQueue.queuedFamilies.isEmpty());
    }

    @Test
    public void staleStudioWorldsFromAnEarlierRunAreDeletedBeforeTheNewOneOpens() throws IOException {
        String staleWorld = "iris-" + UUID.randomUUID();
        Files.createDirectories(server.levelRoot.resolve("dimensions").resolve("iris").resolve(staleWorld));
        Path staleStorage = Files.createDirectories(server.storageRoot.resolve(staleWorld).resolve("region"));
        Files.writeString(staleStorage.resolve("r.0.0.mca"), "chunks");

        coordinator.open(request(StudioOpenKind.JIGSAW, null, false)).join();

        assertFalse(Files.exists(server.storageRoot.resolve(staleWorld)));
        assertTrue(lifecycle.leasedTargets().contains(staleWorld));
        assertTrue(lifecycle.heldTargets().isEmpty());
    }

    @Test
    public void closingAProjectEmptiesItsWorldInStagesAndReleasesTheLease() throws IOException {
        IrisProject project = openProject(StudioOpenKind.STANDARD);
        Path storage = Files.createDirectories(server.storageRoot.resolve(worldName));

        StudioCloseResult result = coordinator.closeProject(project).join();

        assertTrue(result.successful());
        assertTrue(result.unloadCompletedLive());
        assertTrue(result.folderDeletionCompletedLive());
        assertEquals(List.of(
                "evacuate " + worldName,
                "begin maintenance " + worldName,
                "quiesce studio updates",
                "unload " + worldName,
                "close generator",
                "end maintenance " + worldName), server.steps);
        assertFalse(Files.exists(storage));
        assertFalse(project.isOpen());
        assertNull(project.getActiveOpenKind());
        assertEquals(List.of(worldName), lifecycle.leasedTargets());
        assertTrue(lifecycle.heldTargets().isEmpty());
    }

    @Test
    public void aWorldThatStaysLoadedKeepsTheLeaseAndItsFolderAndQueuesItsDeletion() throws IOException {
        IrisProject project = openProject(StudioOpenKind.STANDARD);
        Path storage = Files.createDirectories(server.storageRoot.resolve(worldName));
        server.stuckWorlds.add(worldName);

        StudioCloseResult result = coordinator.closeProject(project).join();

        assertFalse(result.successful());
        assertTrue(result.failureCause().getMessage().startsWith("Studio world family remained loaded"));
        assertFalse(result.unloadCompletedLive());
        assertTrue(result.startupCleanupQueued());
        assertEquals(List.of(worldName), deletionQueue.queuedFamilies);
        assertTrue(Files.exists(storage));
        assertTrue(project.isOpen());
        assertFalse(server.steps.contains("close generator"));
        assertEquals(List.of(worldName), lifecycle.heldTargets());
        assertTrue(logs.reported("Studio cleanup remains incomplete", result.failureCause()));
    }

    @Test
    public void aPlayerWhoCannotBeEvacuatedKeepsTheWorldLoaded() throws IOException {
        IrisProject project = openProject(StudioOpenKind.STANDARD);
        server.evacuationSucceeds = false;

        StudioCloseResult result = coordinator.closeProject(project).join();

        assertFalse(result.successful());
        assertEquals(List.of("evacuate " + worldName), server.steps);
        assertTrue(server.loaded.containsKey(worldName));
    }

    @Test
    public void aCloseRefusedByTheLifecycleQueuesTheWorldWithoutTouchingIt() throws IOException {
        IrisProject project = openProject(StudioOpenKind.STANDARD);
        IllegalStateException busy = new IllegalStateException("another world operation is running");
        lifecycle.refuseLeases(busy);

        StudioCloseResult result = coordinator.closeProject(project).join();

        assertSame(busy, result.failureCause());
        assertTrue(result.startupCleanupQueued());
        assertTrue(server.steps.isEmpty());
        assertTrue(project.isOpen());
    }

    @Test
    public void aProjectWithoutAWorldHasNothingToClose() throws IOException {
        assertEquals(StudioCloseResult.nothingToClose(), coordinator.closeProject(null).join());
        assertEquals(StudioCloseResult.nothingToClose(),
                coordinator.closeProject(new IrisProject(folders.newFolder("closed-pack"))).join());
        assertTrue(server.steps.isEmpty());
    }

    @Test
    public void teleportingIntoAStandardProjectArrivesAsASpectator() throws IOException {
        IrisProject project = openProject(StudioOpenKind.STANDARD);

        assertTrue(coordinator.teleportPlayerToProject(project, BUILDER.id()).join());

        assertEquals(List.of("resolve entry", "teleport " + BUILDER.id() + " to " + worldName + " as SPECTATOR"), server.steps);
    }

    @Test
    public void teleportingIntoAJigsawProjectKeepsTheGameMode() throws IOException {
        IrisProject project = openProject(StudioOpenKind.JIGSAW);

        assertTrue(coordinator.teleportPlayerToProject(project, BUILDER.id()).join());

        assertEquals("teleport " + BUILDER.id() + " to " + worldName + " as CURRENT_GAME_MODE", server.steps.getLast());
    }

    @Test
    public void aTeleportThePlatformRefusesReportsFalse() throws IOException {
        IrisProject project = openProject(StudioOpenKind.STANDARD);
        server.teleportSucceeds = false;

        assertFalse(coordinator.teleportPlayerToProject(project, BUILDER.id()).join());
    }

    @Test
    public void teleportNeedsAPlayerAProjectAndALoadedWorld() throws IOException {
        IrisProject closed = new IrisProject(folders.newFolder("closed-pack"));
        IrisProject unanchored = openProject(StudioOpenKind.STANDARD);
        server.resolvesEntry = false;

        assertFalse(coordinator.teleportPlayerToProject(null, BUILDER.id()).join());
        assertFalse(coordinator.teleportPlayerToProject(closed, null).join());
        assertFailsWith("Studio runtime provider is unavailable.", coordinator.teleportPlayerToProject(closed, BUILDER.id()));
        assertFailsWith("Studio entry point could not be resolved.",
                coordinator.teleportPlayerToProject(unanchored, BUILDER.id()));
    }

    @Test
    public void teleportIntoAnUnloadedWorldFails() throws IOException {
        IrisProject project = new IrisProject(folders.newFolder("unloaded-pack"));
        FakeRuntime runtime = server.loadWorld(worldName);
        runtime.getTarget().getWorld().platformWorld(null);
        project.setActiveProvider(runtime);
        project.setActiveOpenKind(StudioOpenKind.STANDARD);

        assertFailsWith("Studio world is not loaded.", coordinator.teleportPlayerToProject(project, BUILDER.id()));
    }

    private IrisProject openProject(StudioOpenKind kind) throws IOException {
        IrisProject project = new IrisProject(folders.newFolder(kind.name().toLowerCase() + "-pack"));
        project.setActiveProvider(server.loadWorld(worldName));
        project.setActiveOpenKind(kind);
        return project;
    }

    private StudioOpenRequest request(StudioOpenKind kind, IrisProject project, boolean retainOnFailure) {
        return new StudioOpenRequest(FakeStudioWorlds.INSTALLED_DIMENSION, project, null, SEED, worldName,
                BUILDER.name(), kind, retainOnFailure, progress -> stages.add(progress.stage()), finishedWorlds::add, 1L);
    }

    private static void assertFailsWith(String message, CompletableFuture<?> future) {
        CompletionException failure = assertThrows(CompletionException.class, future::join);
        assertEquals(message, failure.getCause().getMessage());
    }
}
