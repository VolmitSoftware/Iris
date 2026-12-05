package art.arcane.iris.testsupport;

import art.arcane.iris.generation.runtime.Engine;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;

/** Lets a mocked engine answer its derived questions from the lower-level parts a test stubs. */
public final class EngineMocks {
    private EngineMocks() {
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

    public static Engine answerPlatformWorldFromStubs(Engine engine) {
        doCallRealMethod().when(engine).requirePlatformWorld(anyString());
        doCallRealMethod().when(engine).structureHooks();
        return engine;
    }
}
