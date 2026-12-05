package art.arcane.iris.studio;

import art.arcane.iris.testsupport.LogCapture;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.testsupport.RegisteredService;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.task.TaskScheduler;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class StudioCloseRecoveryTest {
    @Test
    public void failedGeneratorCloseKeepsMutationReservationWithoutRestartingServer() {
        PlatformChunkGenerator provider = mock(PlatformChunkGenerator.class);
        IllegalStateException failure = new IllegalStateException("generator cleanup failed");
        when(provider.closeAsync()).thenReturn(CompletableFuture.failedFuture(failure));
        LifecycleOperationCoordinator coordinator = mock(LifecycleOperationCoordinator.class);
        LifecycleOperationCoordinator.Lease lease = mock(LifecycleOperationCoordinator.Lease.class);
        when(coordinator.acquire(any(), any(), anyString())).thenReturn(lease);

        try (MockedStatic<LifecycleOperationCoordinator> lifecycle = mockStatic(LifecycleOperationCoordinator.class);
             RegisteredService<ServerRestart> restart = RegisteredService.mocked(ServerRestart.class);
             LogCapture logs = LogCapture.open()) {
            lifecycle.when(LifecycleOperationCoordinator::get).thenReturn(coordinator);

            StudioOpenCoordinator.StudioCloseResult result = close(provider, null).join();

            assertSame(failure, result.failureCause());
            assertTrue(logs.reported(
                    "unloadCompletedLive=true, folderDeletionCompletedLive=true, startupCleanupQueued=false", failure));
            verifyNoInteractions(restart.service());
            verify(lease, never()).close();
        }
    }

    @Test
    public void pendingGeneratorRetainsProjectAndMutationReservationUntilCleanupFinishes() {
        PlatformChunkGenerator provider = mock(PlatformChunkGenerator.class);
        CompletableFuture<Void> generatorClose = new CompletableFuture<>();
        when(provider.closeAsync()).thenReturn(generatorClose);
        IrisProject project = mock(IrisProject.class);
        LifecycleOperationCoordinator coordinator = mock(LifecycleOperationCoordinator.class);
        LifecycleOperationCoordinator.Lease lease = mock(LifecycleOperationCoordinator.Lease.class);
        when(coordinator.acquire(any(), any(), anyString())).thenReturn(lease);

        try (MockedStatic<LifecycleOperationCoordinator> lifecycle = mockStatic(LifecycleOperationCoordinator.class);
             RegisteredService<ServerRestart> restart = RegisteredService.mocked(ServerRestart.class)) {
            lifecycle.when(LifecycleOperationCoordinator::get).thenReturn(coordinator);

            CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close = close(provider, project);
            assertFalse(close.isDone());
            verifyNoInteractions(project);
            verify(lease, never()).close();

            generatorClose.complete(null);
            close.join();

            verify(project).setActiveProvider(null);
            verify(project).setActiveOpenKind(null);
            verify(lease).close();
            verifyNoInteractions(restart.service());
        }
    }

    @Test
    public void cancellingCloseResultDoesNotSkipCleanupOrLeaseRelease() {
        PlatformChunkGenerator provider = mock(PlatformChunkGenerator.class);
        CompletableFuture<Void> generatorClose = new CompletableFuture<>();
        when(provider.closeAsync()).thenReturn(generatorClose);
        IrisProject project = mock(IrisProject.class);
        LifecycleOperationCoordinator coordinator = mock(LifecycleOperationCoordinator.class);
        LifecycleOperationCoordinator.Lease lease = mock(LifecycleOperationCoordinator.Lease.class);
        when(coordinator.acquire(any(), any(), anyString())).thenReturn(lease);

        try (MockedStatic<LifecycleOperationCoordinator> lifecycle = mockStatic(LifecycleOperationCoordinator.class);
             RegisteredService<ServerRestart> restart = RegisteredService.mocked(ServerRestart.class)) {
            lifecycle.when(LifecycleOperationCoordinator::get).thenReturn(coordinator);

            CompletableFuture<StudioOpenCoordinator.StudioCloseResult> result = close(provider, project);
            assertTrue(result.cancel(false));
            assertFalse(generatorClose.isDone());
            verifyNoInteractions(project);
            verify(lease, never()).close();

            generatorClose.complete(null);

            assertTrue(result.isCancelled());
            verify(project).setActiveProvider(null);
            verify(project).setActiveOpenKind(null);
            verify(lease).close();
            verifyNoInteractions(restart.service());
        }
    }

    private CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close(
            PlatformChunkGenerator provider,
            IrisProject project
    ) {
        StudioOpenCoordinator coordinator = new StudioOpenCoordinator(
                mock(StudioWorldPort.class), Runnable::run, mock(TaskScheduler.class));
        return coordinator.closeWorldCoordinated(provider, null, null, false, project);
    }
}
