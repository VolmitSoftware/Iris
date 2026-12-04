package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;

/** Answers an engine double's subterrain cells straight from its complex's planner, as a live engine outside history does. */
public final class PlannedSubterrainCells {
    private PlannedSubterrainCells() {
    }

    public static <E extends Engine> E withPlannedSubterrain(E engine) {
        doAnswer(invocation -> cellAt(engine, invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)))
                .when(engine).getSubterrainCell(anyInt(), anyInt(), anyInt());
        return engine;
    }

    public static SubterrainCell cellAt(Engine engine, int x, int y, int z) {
        IrisComplex complex = engine.getComplex();
        SubterrainPlanner planner = complex == null ? null : SubterrainChunkCells.activePlanner(complex, engine.getDimension());
        return planner == null ? SubterrainCell.OUTSIDE : planner.sample(x, y + engine.getWorld().minHeight(), z);
    }
}
