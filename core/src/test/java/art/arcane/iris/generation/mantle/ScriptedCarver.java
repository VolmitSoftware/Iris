package art.arcane.iris.generation.mantle;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A carving component that cuts what a test says. */
public interface ScriptedCarver {
    void carve(MantleWriter writer, int chunkX, int chunkZ);

    static MantleCarvingComponent of(ScriptedCarver script) {
        MantleCarvingComponent carver = mock(MantleCarvingComponent.class);
        when(carver.isEnabled()).thenReturn(true);
        doAnswer(call -> {
            script.carve(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(carver).carve(any(), anyInt(), anyInt(), any(), any());
        return carver;
    }
}
