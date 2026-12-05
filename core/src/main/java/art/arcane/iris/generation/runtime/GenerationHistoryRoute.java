package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.context.FloatingBiomeOverlay;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.transition.EpochTransition;
import art.arcane.volmlib.util.matter.Matter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * What generation reads from and records into the world history attached to an engine. World history owns the
 * routing; generation only sees the answers it needs while it generates a chunk.
 */
public interface GenerationHistoryRoute {
    List<Matter> decodedObjectContinuations(EpochTransition plan, int chunkX, int chunkZ) throws IOException;

    boolean allowsObjectFootprint(EpochTransition plan, ObjectContinuationBundle.Bounds bounds);

    /** Captures the chunk's natural terrain into the history before content stages run. */
    void captureNaturalTerrain(NaturalTerrainSample terrain) throws IOException;

    void recordFloatingBiomes(int chunkX, int chunkZ, FloatingBiomeOverlay overlay);

    Optional<SubterrainCell> savedSubterrainCell(int blockX, int worldY, int blockZ);
}
