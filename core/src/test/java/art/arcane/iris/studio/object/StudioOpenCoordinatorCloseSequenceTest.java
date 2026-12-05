package art.arcane.iris.studio.object;

import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.testsupport.RegisteredService;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import art.arcane.iris.spi.IrisLogging;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;

public class StudioOpenCoordinatorCloseSequenceTest {
    @Test
    public void updatesDrainBeforeUnloadAndGeneratorClose() {
        ArrayList<String> phases = new ArrayList<>();

        StudioOpenCoordinator.sequenceStudioClose(
                () -> phase(phases, "evacuate"),
                () -> phases.add("maintenance"),
                () -> phase(phases, "quiesce-updates"),
                () -> phase(phases, "unload"),
                () -> phase(phases, "close-generator"),
                () -> phase(phases, "delete-folders")
        ).join();

        assertEquals(List.of("evacuate", "maintenance", "quiesce-updates", "unload", "close-generator", "delete-folders"), phases);
    }

    @Test
    public void activeUpdateKeepsWorldLoadedUntilTerrainCaptureFinishes() {
        ArrayList<String> phases = new ArrayList<>();
        CompletableFuture<Void> update = new CompletableFuture<>();
        CompletableFuture<Void> closed = StudioOpenCoordinator.sequenceStudioClose(
                () -> phase(phases, "evacuate"),
                () -> phases.add("maintenance"),
                () -> {
                    phases.add("quiesce-updates");
                    return update;
                },
                () -> phase(phases, "unload"),
                () -> phase(phases, "close-generator"),
                () -> phase(phases, "delete-folders"));

        assertFalse(closed.isDone());
        assertEquals(List.of("evacuate", "maintenance", "quiesce-updates"), phases);

        update.complete(null);
        closed.join();

        assertEquals(List.of("evacuate", "maintenance", "quiesce-updates", "unload",
                "close-generator", "delete-folders"), phases);
    }

    @Test
    public void failedUpdateDrainKeepsWorldAndGeneratorAvailable() {
        ArrayList<String> phases = new ArrayList<>();
        IllegalStateException failure = new IllegalStateException("update remains active");
        CompletableFuture<Void> closed = StudioOpenCoordinator.sequenceStudioClose(
                () -> phase(phases, "evacuate"),
                () -> phases.add("maintenance"),
                () -> CompletableFuture.failedFuture(failure),
                () -> phase(phases, "unload"),
                () -> phase(phases, "close-generator"),
                () -> phase(phases, "delete-folders"));

        try {
            closed.join();
            fail("Expected update drain failure");
        } catch (CompletionException exception) {
            assertSame(failure, exception.getCause());
        }
        assertEquals(List.of("evacuate", "maintenance"), phases);
    }

    @Test
    public void unloadFailurePreventsGeneratorCloseAndFolderDeletion() {
        ArrayList<String> phases = new ArrayList<>();
        IllegalStateException failure = new IllegalStateException("unload rejected");

        try {
            StudioOpenCoordinator.sequenceStudioClose(
                    () -> phase(phases, "evacuate"),
                    () -> phases.add("maintenance"),
                    () -> phase(phases, "quiesce-updates"),
                    () -> {
                        phases.add("unload");
                        return CompletableFuture.failedFuture(failure);
                    },
                    () -> phase(phases, "close-generator"),
                    () -> phase(phases, "delete-folders")
            ).join();
            fail("Expected unload failure");
        } catch (CompletionException exception) {
            assertSame(failure, exception.getCause());
        }

        assertEquals(List.of("evacuate", "maintenance", "quiesce-updates", "unload"), phases);
    }

    @Test
    public void evacuationFailureNeverEntersMaintenance() {
        ArrayList<String> phases = new ArrayList<>();
        IllegalStateException failure = new IllegalStateException("evacuation failed");

        try {
            StudioOpenCoordinator.sequenceStudioClose(
                    () -> {
                        phases.add("evacuate");
                        return CompletableFuture.failedFuture(failure);
                    },
                    () -> phases.add("maintenance"),
                    () -> phase(phases, "quiesce-updates"),
                    () -> phase(phases, "unload"),
                    () -> phase(phases, "close-generator"),
                    () -> phase(phases, "delete-folders")
            ).join();
            fail("Expected evacuation failure");
        } catch (CompletionException exception) {
            assertSame(failure, exception.getCause());
        }

        assertEquals(List.of("evacuate"), phases);
    }

    @Test
    public void generatorCloseFailurePreventsFolderDeletion() {
        ArrayList<String> phases = new ArrayList<>();
        IllegalStateException failure = new IllegalStateException("close rejected");

        try {
            StudioOpenCoordinator.sequenceStudioClose(
                    () -> phase(phases, "evacuate"),
                    () -> phases.add("maintenance"),
                    () -> phase(phases, "quiesce-updates"),
                    () -> phase(phases, "unload"),
                    () -> {
                        phases.add("close-generator");
                        return CompletableFuture.failedFuture(failure);
                    },
                    () -> phase(phases, "delete-folders")
            ).join();
            fail("Expected generator close failure");
        } catch (CompletionException exception) {
            assertSame(failure, exception.getCause());
        }

        assertEquals(List.of("evacuate", "maintenance", "quiesce-updates", "unload", "close-generator"), phases);
    }

    @Test
    public void slowCloseKeepsWaitingAndFinishesRemainingPhasesWithoutRestart() {
        ArrayList<String> phases = new ArrayList<>();
        CompletableFuture<Void> unload = new CompletableFuture<>();
        AtomicReference<Runnable> warning = new AtomicReference<>();
        try (RegisteredService<ServerRestart> restart = RegisteredService.mocked(ServerRestart.class);
             MockedStatic<IrisLogging> logging = mockStatic(IrisLogging.class)) {
            CompletableFuture<Void> close = StudioOpenCoordinator.sequenceStudioClose(
                    () -> phase(phases, "evacuate"),
                    () -> phases.add("maintenance"),
                    () -> phase(phases, "quiesce-updates"),
                    () -> {
                        phases.add("unload");
                        return unload;
                    },
                    () -> phase(phases, "close-generator"),
                    () -> phase(phases, "delete-folders"));
            StudioOpenCoordinator.warnOnSlowClose(close, "studio-world", warning::set);

            warning.get().run();
            assertFalse(close.isDone());
            assertFalse(unload.isDone());
            assertEquals(List.of("evacuate", "maintenance", "quiesce-updates", "unload"), phases);
            verifyNoInteractions(restart.service());

            unload.complete(null);
            close.join();

            assertEquals(List.of("evacuate", "maintenance", "quiesce-updates", "unload", "close-generator", "delete-folders"), phases);
            verifyNoInteractions(restart.service());
        }
    }

    private static CompletableFuture<Void> phase(List<String> phases, String phase) {
        phases.add(phase);
        return CompletableFuture.completedFuture(null);
    }
}
