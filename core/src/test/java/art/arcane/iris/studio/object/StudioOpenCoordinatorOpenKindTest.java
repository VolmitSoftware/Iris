package art.arcane.iris.studio.object;

import art.arcane.iris.world.DatapackPreparation;
import art.arcane.iris.studio.StudioOpenKind;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.IrisCreator;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StudioOpenCoordinatorOpenKindTest {
    @Test
    public void standardStudioOwnsWorkspaceAndEntryTeleport() {
        StudioOpenKind kind = StudioOpenKind.STANDARD;

        assertTrue(kind.openWorkspace());
        assertTrue(kind.teleportThroughStandardEntry());
        assertTrue(kind.prepareGeneratorState());
        assertEquals(
                DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY,
                kind.datapackPreparation());
    }

    @Test
    public void ordinaryStudioKindsReuseOnlyAnUnchangedLoadedRuntime() {
        for (StudioOpenKind kind : StudioOpenKind.values()) {
            if (kind == StudioOpenKind.FORCED_STANDARD) {
                continue;
            }
            assertEquals(
                    DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY,
                    kind.datapackPreparation());
        }
    }

    @Test
    public void forcedStandardStudioAttemptsTheLoadedRuntime() {
        StudioOpenKind kind = StudioOpenKind.FORCED_STANDARD;

        assertTrue(kind.openWorkspace());
        assertTrue(kind.teleportThroughStandardEntry());
        assertTrue(kind.prepareGeneratorState());
        assertEquals(
                DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME,
                kind.datapackPreparation());
    }

    @Test
    public void objectStudioOwnsWorkspaceWithoutUsingTheStandardEntry() {
        StudioOpenKind kind = StudioOpenKind.OBJECT;

        assertTrue(kind.openWorkspace());
        assertFalse(kind.teleportThroughStandardEntry());
        assertFalse(kind.prepareGeneratorState());
    }

    @Test
    public void jigsawStudioLeavesWorkspaceClosedAndUsesItsDestinationTeleport() {
        StudioOpenKind kind = StudioOpenKind.JIGSAW;

        assertFalse(kind.openWorkspace());
        assertFalse(kind.teleportThroughStandardEntry());
        assertFalse(kind.prepareGeneratorState());
        assertEquals(
                DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY,
                kind.datapackPreparation());
    }

    @Test
    public void studioRequestRetainsExplicitOpenKind() {
        IrisProject project = new IrisProject(new File("overworld"));
        StudioOpenCoordinator.StudioOpenRequest request =
                StudioOpenCoordinator.StudioOpenRequest.studioProject(
                        project,
                        null,
                        1337L,
                        StudioOpenKind.JIGSAW,
                        null,
                        null);

        assertEquals(StudioOpenKind.JIGSAW, request.openKind());
        assertTrue(request.requestedAtNanos() > 0L);
    }
}
