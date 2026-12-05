package art.arcane.iris.studio;

import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.datapack.TestDatapacks;
import art.arcane.iris.studio.StudioOpenCoordinator.StudioCloseResult;
import art.arcane.iris.studio.StudioOpenCoordinator.StudioOpenResult;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.workspace.StudioProjectWorlds;
import art.arcane.iris.testsupport.LogCapture;
import art.arcane.iris.testsupport.RegisteredService;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ServerStudioTest {
    private static final PlayerIdentity OWNER = new PlayerIdentity(UUID.fromString("00000000-0000-0000-0000-0000000000aa"), "Owner");
    private static final long SEED = 42L;

    @Rule
    public final TemporaryFolder folders = new TemporaryFolder();
    @Rule
    public final LogCapture logs = LogCapture.install();

    private final ImmediateServerThread serverThread = new ImmediateServerThread();
    private final RecordingDeletionQueue deletionQueue = new RecordingDeletionQueue();
    private final SwitchableCloseGuard closeGuard = new SwitchableCloseGuard();
    private final SwitchableBlockPlugins blockPlugins = new SwitchableBlockPlugins();
    private final RecordingFeedback owner = RecordingFeedback.player(OWNER);
    private final List<OpenDisplay> displays = new ArrayList<>();
    private final List<NativeWorld> finishedWorlds = new ArrayList<>();
    private FakeStudioWorlds server;
    private StudioProjectWorlds projectWorlds;
    private ServerStudio studio;
    private RecordedLifecycle lifecycle;
    private RegisteredService<WorldDeletionQueue> registeredQueue;
    private String firstPack;
    private String secondPack;

    @Before
    public void startStudio() throws IOException {
        serverThread.primaryThread = true;
        server = new FakeStudioWorlds(folders.newFolder("level").toPath(), folders.newFolder("storage").toPath());
        File workspace = folders.newFolder("packs");
        projectWorlds = new StudioProjectWorlds(new StudioOpenCoordinator(server, Runnable::run, Runnable::run, serverThread),
                (viewer, stage, progress, complete, failed) -> displays.add(new OpenDisplay(viewer, complete, failed)));
        studio = new ServerStudio(name -> new File(workspace, name), projectWorlds, closeGuard,
                new StudioOpenAdmission(ignored -> null, TestDatapacks.runtime(), () -> blockPlugins), serverThread);
        lifecycle = new RecordedLifecycle();
        registeredQueue = RegisteredService.of(WorldDeletionQueue.class, deletionQueue);
        firstPack = installLoadablePack();
        secondPack = installLoadablePack();
    }

    @After
    public void stopStudio() {
        PackValidationRegistry.remove(firstPack);
        PackValidationRegistry.remove(secondPack);
        registeredQueue.close();
        lifecycle.close();
    }

    @Test
    public void anAdmittedOpenAnnouncesItselfAndBecomesTheActiveProject() {
        studio.open(owner, SEED, firstPack, StudioOpenKind.JIGSAW, finishedWorlds::add);

        assertTrue(studio.isProjectOpen());
        assertEquals(firstPack, studio.getActiveProject().getName());
        assertEquals(1, owner.infos.size());
        assertEquals(1, finishedWorlds.size());
        assertTrue(displays.getFirst().complete().get());
        assertFalse(displays.getFirst().failed().get());
    }

    @Test
    public void openingAnotherPackClosesTheWorldOfTheOneBefore() {
        StudioOpenResult first = open(firstPack);

        StudioOpenResult second = open(secondPack);

        assertEquals(secondPack, studio.getActiveProject().getName());
        assertFalse(server.loaded.containsKey(first.world().name()));
        assertTrue(server.loaded.containsKey(second.world().name()));
        assertTrue(server.steps.contains("unload " + first.world().name()));
    }

    @Test
    public void aTrackedOpenRunsItsPreparationOnceTheOldWorldIsClosed() {
        StudioOpenResult first = open(firstPack);
        List<Boolean> firstLoadedWhenPrepared = new ArrayList<>();

        studio.openTracked(owner, SEED, secondPack, StudioOpenKind.JIGSAW,
                () -> firstLoadedWhenPrepared.add(server.loaded.containsKey(first.world().name())), finishedWorlds::add).join();

        assertEquals(List.of(false), firstLoadedWhenPrepared);
    }

    @Test
    public void aPackThatFailedValidationIsRefusedWithItsReasons() {
        String broken = installPack(List.of("Biome 'broken' has no regions."));
        try {
            CompletionException refusal = assertThrows(CompletionException.class, () -> studio.openTracked(
                    owner, SEED, broken, StudioOpenKind.JIGSAW, () -> {
                    }, finishedWorlds::add).join());
            studio.open(owner, SEED, broken, StudioOpenKind.JIGSAW, finishedWorlds::add);

            assertTrue(refusal.getCause() instanceof BrokenPackException);
            assertEquals(List.of("Biome 'broken' has no regions."), ((BrokenPackException) refusal.getCause()).getReasons());
            assertEquals(2, owner.reports.size());
            assertFalse(studio.hasActiveProject());
            assertTrue(server.steps.isEmpty());
        } finally {
            PackValidationRegistry.remove(broken);
        }
    }

    @Test
    public void anOpenWaitsForABlockPluginAndProceedsOnceThePackRevalidates() {
        String waiting = installPack(List.of("Unknown block 'nexo:ruby_ore'."));
        blockPlugins.awaitsBlocks = true;
        try {
            CompletableFuture<StudioOpenResult> opening = studio.openTracked(owner, SEED, waiting, StudioOpenKind.JIGSAW,
                    () -> {
                    }, finishedWorlds::add);

            assertFalse(opening.isDone());
            assertEquals("the owner hears why the open waits", 1, owner.infos.size());

            blockPlugins.awaitsBlocks = false;
            PackValidationRegistry.publish(new PackValidationResult(waiting, List.of(), List.of(), 2L));

            opening.join();
            assertEquals(waiting, studio.getActiveProject().getName());
            assertEquals(1, serverThread.serverThreadHops);
        } finally {
            PackValidationRegistry.remove(waiting);
        }
    }

    @Test
    public void aValidationOlderThanALoadedBlockPluginWaitsForTheUntrackedOpenToo() {
        String stale = installPack(List.of("Unknown block 'nexo:ruby_ore'."));
        blockPlugins.providesMissingBlocks = true;
        try {
            studio.open(owner, SEED, stale, StudioOpenKind.JIGSAW, finishedWorlds::add);
            assertFalse(studio.hasActiveProject());

            blockPlugins.providesMissingBlocks = false;
            PackValidationRegistry.publish(new PackValidationResult(stale, List.of(), List.of(), 2L));

            assertEquals(stale, studio.getActiveProject().getName());
        } finally {
            PackValidationRegistry.remove(stale);
        }
    }

    @Test
    public void aFailedOpenTellsTheOwnerAndLeavesNoActiveProject() {
        server.installedDimensions.remove(firstPack);

        studio.open(owner, SEED, firstPack, StudioOpenKind.JIGSAW, finishedWorlds::add);

        assertFalse(studio.hasActiveProject());
        assertEquals(1, owner.messages.size());
        assertTrue(displays.getFirst().failed().get());
        assertTrue(displays.getFirst().complete().get());
    }

    @Test
    public void aReplacementWaitsForTheOwnersOwnCloseFirst() {
        open(firstPack);
        CompletableFuture<Void> ownerClose = new CompletableFuture<>();
        closeGuard.ownerClose = ownerClose;

        studio.open(owner, SEED, secondPack, StudioOpenKind.JIGSAW, finishedWorlds::add);
        assertEquals(firstPack, studio.getActiveProject().getName());

        ownerClose.complete(null);

        assertEquals(secondPack, studio.getActiveProject().getName());
        assertEquals(List.of(firstPack + " for " + OWNER.id()), closeGuard.awaitedReplacements);
    }

    @Test
    public void aReplacementWhoseProjectWentAwayWhileWaitingIsAbandoned() {
        open(firstPack);
        CompletableFuture<Void> ownerClose = new CompletableFuture<>();
        closeGuard.ownerClose = ownerClose;
        studio.open(owner, SEED, secondPack, StudioOpenKind.JIGSAW, finishedWorlds::add);

        IrisProject released = studio.releaseForShutdown();
        ownerClose.complete(null);

        assertEquals(firstPack, released.getName());
        assertFalse(studio.hasActiveProject());
        assertEquals(1, owner.errors.size());
        assertEquals(1, serverThread.serverThreadHops);
    }

    @Test
    public void aWorldThatWillNotCloseKeepsItsProjectAndTellsTheOwner() {
        StudioOpenResult first = open(firstPack);
        server.stuckWorlds.add(first.world().name());

        studio.open(owner, SEED, secondPack, StudioOpenKind.JIGSAW, finishedWorlds::add);

        assertEquals(firstPack, studio.getActiveProject().getName());
        assertEquals(1, owner.errors.size());
        assertEquals(1, serverThread.serverThreadHops);
    }

    @Test
    public void aGuardedProjectRefusesToClose() {
        open(firstPack);
        closeGuard.refusal = Optional.of("A jigsaw session is still saving.");

        CompletionException refusal = assertThrows(CompletionException.class, () -> studio.close().join());

        assertEquals("A jigsaw session is still saving.", refusal.getCause().getMessage());
        assertTrue(studio.isProjectOpen());
    }

    @Test
    public void closingTheStudioEmptiesItsWorld() {
        StudioOpenResult opened = open(firstPack);

        StudioCloseResult result = studio.close().join();

        assertTrue(result.successful());
        assertFalse(studio.hasActiveProject());
        assertFalse(server.loaded.containsKey(opened.world().name()));
        assertEquals(StudioCloseResult.nothingToClose(), studio.close().join());
    }

    @Test
    public void teleportGoesToTheOpenProjectsEntry() {
        StudioOpenResult opened = open(firstPack);

        assertTrue(studio.teleport(OWNER.id()).join());

        assertEquals("teleport " + OWNER.id() + " to " + opened.world().name() + " as CURRENT_GAME_MODE", server.steps.getLast());
    }

    @Test
    public void teleportWithoutAnOpenProjectFails() {
        CompletionException failure = assertThrows(CompletionException.class, () -> studio.teleport(OWNER.id()).join());

        assertEquals("No active Studio project is available for teleport.", failure.getCause().getMessage());
    }

    @Test
    public void reopeningAnOpenProjectClosesItsWorldFirst() throws IOException {
        IrisProject project = new IrisProject(folders.newFolder("direct", firstPack));
        StudioOpenResult first = projectWorlds.open(project, owner, SEED, StudioOpenKind.JIGSAW, finishedWorlds::add, 1L).join();

        StudioOpenResult second = projectWorlds.open(project, owner, SEED, StudioOpenKind.JIGSAW, finishedWorlds::add, 1L).join();

        assertFalse(server.loaded.containsKey(first.world().name()));
        assertSame(server.runtime, project.getActiveProvider());
        assertTrue(server.loaded.containsKey(second.world().name()));
        assertEquals(StudioCloseResult.nothingToClose(),
                projectWorlds.close(new IrisProject(folders.newFolder("never-opened"))).join());
    }

    private StudioOpenResult open(String pack) {
        StudioOpenResult result = studio.openTracked(owner, SEED, pack, StudioOpenKind.JIGSAW, () -> {
        }, finishedWorlds::add).join();
        assertEquals(pack, studio.getActiveProject().getName());
        return result;
    }

    private String installLoadablePack() {
        return installPack(List.of());
    }

    private String installPack(List<String> blockingErrors) {
        String pack = "pack-" + UUID.randomUUID();
        server.installedDimensions.add(pack);
        PackValidationRegistry.publish(new PackValidationResult(pack, blockingErrors, List.of(), 1L));
        return pack;
    }

    private record OpenDisplay(Object viewer, AtomicBoolean complete, AtomicBoolean failed) {
    }

    private static final class SwitchableCloseGuard implements StudioCloseGuard {
        final List<String> awaitedReplacements = new ArrayList<>();
        Optional<String> refusal = Optional.empty();
        CompletableFuture<Void> ownerClose;

        @Override
        public Optional<String> closeRefusal(String projectName) {
            return refusal;
        }

        @Override
        public Optional<CompletableFuture<Void>> awaitReplacementClose(String projectName, UUID ownerId) {
            if (ownerClose == null) {
                return Optional.empty();
            }
            awaitedReplacements.add(projectName + " for " + ownerId);
            return Optional.of(ownerClose);
        }
    }

    private static final class SwitchableBlockPlugins implements BlockPluginReadiness {
        boolean awaitsBlocks;
        boolean providesMissingBlocks;

        @Override
        public boolean awaitsBlocksFor(PackValidationResult validation) {
            return awaitsBlocks;
        }

        @Override
        public boolean providesBlocksMissingFrom(PackValidationResult validation) {
            return providesMissingBlocks;
        }
    }
}
