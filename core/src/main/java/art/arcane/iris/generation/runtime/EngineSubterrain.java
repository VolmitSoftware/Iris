package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;

import java.util.Optional;

/**
 * Answers subterrain cells for the runtime the calling thread sees. Outside a runtime scope, saved generation
 * history answers first; planned cells come only from a dimension whose subterrain features are enabled.
 */
final class EngineSubterrain {
    private final EngineRuntimeView runtimeView;
    private final GenerationHistoryAttachment generationHistory;
    private volatile DimensionGate gate;

    EngineSubterrain(EngineRuntimeView runtimeView, GenerationHistoryAttachment generationHistory) {
        this.runtimeView = runtimeView;
        this.generationHistory = generationHistory;
    }

    @BlockCoordinates
    SubterrainCell cell(int x, int y, int z) {
        EngineThreadState.Frame frame = runtimeView.frame();
        Optional<SubterrainCell> saved = savedCell(frame, x, y, z);
        if (saved.isPresent()) {
            return saved.get();
        }
        if (frame == null || frame.assembly == null && (frame.environment == null || frame.binding != null)) {
            return selectedRuntimeCell(frame, x, y, z);
        }
        SubterrainPlanner planner = plannerIn(frame);
        return planner == null ? SubterrainCell.OUTSIDE
                : planner.sample(x, y + runtimeView.targetIn(frame).getWorld().minHeight(), z);
    }

    @ChunkCoordinates
    SubterrainChunkCells chunkCells(Engine engine, int chunkX, int chunkZ) {
        EngineThreadState.Frame frame = runtimeView.frame();
        if (readsSavedHistory(frame)) {
            return SubterrainChunkCells.delegated(engine);
        }
        SubterrainPlanner planner = plannerIn(frame);
        return SubterrainChunkCells.planned(engine, planner, chunkX, chunkZ,
                planner == null ? 0 : runtimeView.targetIn(frame).getWorld().minHeight());
    }

    private Optional<SubterrainCell> savedCell(EngineThreadState.Frame frame, int x, int y, int z) {
        GenerationHistoryRuntimeRouter router = generationHistory.router();
        if (!outsideRuntimeScope(frame) || router == null) {
            return Optional.empty();
        }
        return router.biomes().subterrainCell(x, y + runtimeView.targetIn(frame).getWorld().minHeight(), z);
    }

    private boolean readsSavedHistory(EngineThreadState.Frame frame) {
        return outsideRuntimeScope(frame) && generationHistory.router() != null;
    }

    private static boolean outsideRuntimeScope(EngineThreadState.Frame frame) {
        return frame == null || frame.binding == null;
    }

    private SubterrainCell selectedRuntimeCell(EngineThreadState.Frame frame, int x, int y, int z) {
        GenerationRuntime current = runtimeView.selected(frame);
        if (current == null) {
            return SubterrainCell.OUTSIDE;
        }
        SubterrainPlanner planner = admittedPlanner(current.complex(), current.dimension());
        return planner == null ? SubterrainCell.OUTSIDE
                : planner.sample(x, y + current.target().getWorld().minHeight(), z);
    }

    private SubterrainPlanner plannerIn(EngineThreadState.Frame frame) {
        IrisComplex complex = runtimeView.complexIn(frame);
        return complex == null ? null : admittedPlanner(complex, runtimeView.dimensionIn(frame));
    }

    private SubterrainPlanner admittedPlanner(IrisComplex complex, IrisDimension dimension) {
        if (complex == null || dimension == null) {
            return null;
        }
        DimensionGate current = gate;
        if (current == null || current.dimension() != dimension) {
            current = new DimensionGate(dimension, SubterrainChunkCells.admits(dimension));
            gate = current;
        }
        return current.admitted() ? complex.getSubterrainPlanner() : null;
    }

    private record DimensionGate(IrisDimension dimension, boolean admitted) {
    }
}
