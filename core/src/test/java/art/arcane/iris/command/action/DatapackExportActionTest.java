package art.arcane.iris.command.action;

import art.arcane.iris.localization.DirectorCommandMessages;
import art.arcane.iris.pack.datapack.export.ContentTrim;
import art.arcane.iris.pack.datapack.export.GenerationCost;
import art.arcane.iris.pack.datapack.export.WorldgenExportRequest;
import art.arcane.iris.pack.datapack.export.WorldgenExportResult;
import art.arcane.iris.pack.datapack.export.WorldgenExportService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DatapackExportActionTest {
    private static final int RESOURCE_TOTAL = 8;

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final RecordingCaller caller = new RecordingCaller();
    private final List<WorldgenExportResult> presented = new ArrayList<>();
    private final List<Runnable> backgroundWork = new ArrayList<>();

    @Test
    public void anInvalidRequestIsAnsweredAndNothingStarts() {
        DatapackExportAction action = new DatapackExportAction(failingService(), backgroundWork::add);

        boolean started = action.start(caller, request().version("1.21.1").build(), presented::add);

        assertFalse(started);
        assertEquals(List.of("ERROR Invalid datapack export arguments: Unsupported datapack export version '1.21.1'. Supported: 26.3"),
                caller.replies);
        assertTrue(backgroundWork.isEmpty());
    }

    @Test
    public void anAcceptedRequestIsAcknowledgedBeforeTheBackgroundWorkRuns() {
        DatapackExportAction action = new DatapackExportAction(failingService(), backgroundWork::add);

        boolean started = action.start(caller, request().build(), presented::add);

        assertTrue(started);
        assertEquals(List.of("INFO Exporting overworld as a datapack for Minecraft 26.3..."), caller.replies);
        assertEquals(1, backgroundWork.size());
    }

    @Test
    public void progressIsDeliveredForEveryStageAndEachQuarterOfTheResources() {
        WorldgenExportResult exported = exported();
        WorldgenExportService service = (request, progress) -> {
            progress.stage("load");
            for (int done = 1; done <= RESOURCE_TOTAL; done++) {
                progress.resources(done, RESOURCE_TOTAL);
            }
            return exported;
        };

        new DatapackExportAction(service, Runnable::run).start(caller, request().build(), presented::add);

        assertEquals(List.of(
                "INFO Exporting overworld as a datapack for Minecraft 26.3...",
                "PROGRESS Datapack export: load",
                "PROGRESS Datapack export: 2/8 resources",
                "PROGRESS Datapack export: 4/8 resources",
                "PROGRESS Datapack export: 6/8 resources",
                "PROGRESS Datapack export: 8/8 resources"), caller.replies);
        assertEquals(List.of(exported), presented);
        assertEquals(6, caller.deliveries);
    }

    @Test
    public void aFailingExportIsAnsweredThroughDeliveryAndPresentsNothing() {
        new DatapackExportAction(failingService(), Runnable::run).start(caller, request().build(), presented::add);

        assertEquals(List.of(
                "INFO Exporting overworld as a datapack for Minecraft 26.3...",
                "ERROR Datapack export failed:  - disk full"), caller.replies);
        assertEquals(1, caller.deliveries);
        assertTrue(presented.isEmpty());
    }

    @Test
    public void theOutcomeKeyFollowsTheResultStatus() {
        Path output = temporaryFolder.getRoot().toPath();

        assertSame(DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_EXPORTED, DatapackExportAction.outcomeKey(exported()));
        assertSame(DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_REJECTED,
                DatapackExportAction.outcomeKey(WorldgenExportResult.rejected(output, "exists", List.of())));
        assertSame(DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_FAILED,
                DatapackExportAction.outcomeKey(WorldgenExportResult.failed(output, "broken", List.of())));
    }

    private WorldgenExportResult exported() {
        return WorldgenExportResult.exported(temporaryFolder.getRoot().toPath().resolve("export.zip"), List.of(), Map.of(),
                ContentTrim.NONE, GenerationCost.NONE);
    }

    private static WorldgenExportService failingService() {
        return (request, progress) -> {
            throw new IllegalStateException("disk full");
        };
    }

    private WorldgenExportRequest.Builder request() {
        Path root = temporaryFolder.getRoot().toPath();
        return WorldgenExportRequest.builder()
                .pack(root.resolve("packs").resolve("overworld"))
                .dimension("overworld")
                .exportRoot(root.resolve("exports"));
    }
}
