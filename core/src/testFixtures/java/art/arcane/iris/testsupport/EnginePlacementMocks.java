package art.arcane.iris.testsupport;

import art.arcane.iris.generation.runtime.Engine;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doCallRealMethod;

/** Lets a mocked engine answer object placement questions from the complex and dimension a test stubs. */
public final class EnginePlacementMocks {
    private EnginePlacementMocks() {
    }

    public static Engine answerPlacementFromStubs(Engine engine) {
        doCallRealMethod().when(engine).samplesTerrain();
        doCallRealMethod().when(engine).hostSurfaceHeight(anyInt(), anyInt(), anyBoolean());
        doCallRealMethod().when(engine).terrainHeightAt(anyDouble(), anyDouble());
        doCallRealMethod().when(engine).slopeAt(anyInt(), anyInt());
        doCallRealMethod().when(engine).rockAt(anyInt(), anyInt());
        doCallRealMethod().when(engine).hasBedrockFloor();
        doCallRealMethod().when(engine).dimensionFluidHeight();
        doCallRealMethod().when(engine).waterHeadAt(anyInt(), anyInt());
        doCallRealMethod().when(engine).waterColumnAt(anyInt(), anyInt());
        doCallRealMethod().when(engine).hasWaterOrShore(anyInt(), anyInt());
        return engine;
    }
}
