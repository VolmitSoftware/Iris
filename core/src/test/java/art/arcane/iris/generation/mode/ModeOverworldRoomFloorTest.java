package art.arcane.iris.generation.mode;

import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.runtime.EngineStage;
import art.arcane.iris.generation.stage.IrisBiomeActuator;
import art.arcane.iris.generation.stage.IrisCarveModifier;
import art.arcane.iris.generation.stage.IrisCustomModifier;
import art.arcane.iris.generation.stage.IrisDecorantActuator;
import art.arcane.iris.generation.stage.IrisDepositModifier;
import art.arcane.iris.generation.stage.IrisFloatingChildBiomeModifier;
import art.arcane.iris.generation.stage.IrisPostModifier;
import art.arcane.iris.generation.stage.IrisTerrainNormalActuator;
import art.arcane.iris.generation.stage.IrisTransitionGeometryActuator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

public class ModeOverworldRoomFloorTest {
    private static final int FLOOR = 1;

    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    @Test
    public void plantsAreJudgedOnThePaintedRoomFloorAndNotOnTheStoredRock() {
        NativeBlockState air = mock(NativeBlockState.class);
        when(air.isAir()).thenReturn(true);
        NativeBlockState rock = mock(NativeBlockState.class);
        NativeBlockState moss = mock(NativeBlockState.class);
        NativeBlockState fern = mock(NativeBlockState.class);
        for (NativeBlockState state : List.of(air, rock, moss, fern)) {
            when(state.key()).thenReturn("minecraft:test");
        }
        when(fern.isDecorant()).thenReturn(true);
        when(fern.canPlaceOnto(moss)).thenReturn(true);
        when(platform.registries().block("AIR")).thenReturn(air);
        when(platform.registries().block("WATER")).thenReturn(mock(NativeBlockState.class));

        Engine engine = engine(rock);
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, 16, 16);
        List<MockedConstruction<?>> stages = new ArrayList<>();
        try {
            for (Class<?> stage : List.of(IrisTransitionGeometryActuator.class, IrisTerrainNormalActuator.class, IrisBiomeActuator.class,
                    IrisDecorantActuator.class, IrisPostModifier.class, IrisDepositModifier.class, IrisCustomModifier.class,
                    IrisFloatingChildBiomeModifier.class)) {
                stages.add(mockConstruction(stage));
            }
            stages.add(mockConstruction(IrisCarveModifier.class, (cave, context) -> {
                doAnswer(call -> {
                    fill(blocks, FLOOR, moss);
                    fill(blocks, FLOOR + 1, fern);
                    return null;
                }).when(cave).decorateNaturalCaves(anyInt(), anyInt(), any(), any());
                doAnswer(call -> {
                    fill(blocks, FLOOR, moss);
                    return null;
                }).when(cave).preserveSubterrain(anyInt(), anyInt(), any());
            }));

            for (EngineStage stage : new ModeOverworld(engine).getStages()) {
                stage.generate(0, 0, blocks, null, false, mock(ChunkContext.class));
            }
        } finally {
            stages.forEach(MockedConstruction::close);
        }

        assertSame(moss, blocks.getRaw(4, FLOOR, 9));
        assertSame(fern, blocks.getRaw(4, FLOOR + 1, 9));
    }

    private static Engine engine(NativeBlockState storedRock) {
        Engine engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        when(engine.getMetrics()).thenReturn(mock(EngineMetrics.class, RETURNS_DEEP_STUBS));
        MultiBurst pool = mock(MultiBurst.class);
        when(engine.burst()).thenReturn(pool);
        when(pool.burst(false)).thenAnswer(call -> {
            BurstExecutor burst = new BurstExecutor(mock(ExecutorService.class), 16);
            burst.setMulticore(false);
            return burst;
        });
        EngineMantle mantle = mock(EngineMantle.class);
        when(engine.getMantle()).thenReturn(mantle);
        doAnswer(call -> {
            Hunk<NativeBlockState> output = call.getArgument(2);
            fill(output, FLOOR, storedRock);
            return null;
        }).when(mantle).insertMatter(anyInt(), anyInt(), any(), anyBoolean(), any());
        return engine;
    }

    private static void fill(Hunk<NativeBlockState> blocks, int y, NativeBlockState state) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                blocks.setRaw(x, y, z, state);
            }
        }
    }
}
