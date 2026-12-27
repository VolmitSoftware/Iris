package art.arcane.iris.studio.workspace;

import art.arcane.iris.localization.RuntimeProgressMessages;
import art.arcane.iris.studio.object.StudioOpenCoordinator.StudioOpenProgress;
import art.arcane.iris.world.runtime.EntryTerrain;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

public class StudioOpenProgressReporterTest {
    @Test
    public void everyStageOfAnOpeningHasItsOwnMessage() {
        List<String> stages = List.of("queued", "resolve_dimension", "validate_pack", "install_datapacks", "prepare_world_pack",
                "prepare_generator", "create_world", "teleport_player", "finalize_open");

        for (String stage : stages) {
            assertNotSame(stage, RuntimeProgressMessages.STUDIO_STAGE_INITIALIZING, StudioOpenProgressReporter.stageKey(stage));
        }
        assertEquals(stages.size(), stages.stream().map(StudioOpenProgressReporter::stageKey).distinct().count());
        assertSame(RuntimeProgressMessages.STUDIO_STAGE_TELEPORT_PLAYER, StudioOpenProgressReporter.stageKey("teleport_player"));
    }

    @Test
    public void theEntryShowsItsWorkAndCountsItsChunks() {
        assertEquals("Preparing generator", text(EntryTerrain.Stage.PREPARE_GENERATOR, 0));
        assertEquals("Planning structures", text(EntryTerrain.Stage.PLAN_STRUCTURES, 0));
        assertEquals("Generating 12 / 49 chunks", text(EntryTerrain.Stage.GENERATE_CHUNKS, 12));
    }

    private static String text(EntryTerrain.Stage stage, int generated) {
        return StudioOpenProgressReporter.describeStage(new StudioOpenProgress(0.5D, "generate_chunks",
                new EntryTerrain.Progress(stage, generated, 49)));
    }
}
