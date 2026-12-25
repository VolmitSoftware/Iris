package art.arcane.iris.studio.object;

import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.IrisCreator;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StudioOpenCoordinatorOpenKindTest {
    @Test
    public void onlyAForcedStudioReusesAChangedRuntime() {
        assertEquals(IrisCreator.DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY,
                StudioOpenCoordinator.StudioOpenKind.STANDARD.datapackPreparation());
        assertEquals(IrisCreator.DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME,
                StudioOpenCoordinator.StudioOpenKind.FORCED.datapackPreparation());
    }

    @Test
    public void studioRequestRetainsExplicitOpenKind() {
        IrisProject project = new IrisProject(new File("overworld"));
        StudioOpenCoordinator.StudioOpenRequest request =
                StudioOpenCoordinator.StudioOpenRequest.studioProject(
                        project,
                        null,
                        1337L,
                        StudioOpenCoordinator.StudioOpenKind.FORCED,
                        null,
                        null);

        assertEquals(StudioOpenCoordinator.StudioOpenKind.FORCED, request.openKind());
        assertTrue(request.requestedAtNanos() > 0L);
    }
}
