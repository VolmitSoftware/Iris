package art.arcane.iris.generation.mantle;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class MantlePassTest {
    @Test
    public void structuresAreAskedForAsFarOutAsAPassThatAsksRuns() {
        MantleComponent silent = component(true, -1);
        MantleComponent asking = component(true, 2);
        MantleComponent disabled = component(false, 30);

        assertEquals(8, MantlePass.structureQueryRadius(List.of(
                new MantlePass(List.of(silent), 14, 0),
                new MantlePass(List.of(asking, silent, disabled), 6, 0),
                new MantlePass(List.of(asking), 3, 0))));
        assertEquals(0, MantlePass.structureQueryRadius(List.of(new MantlePass(List.of(silent, disabled), 14, 0))));
        assertEquals(0, MantlePass.structureQueryRadius(List.of()));
    }

    private static MantleComponent component(boolean enabled, int structureReach) {
        MantleComponent component = mock(MantleComponent.class);
        when(component.isEnabled()).thenReturn(enabled);
        when(component.getStructureReach()).thenReturn(structureReach);
        return component;
    }
}
