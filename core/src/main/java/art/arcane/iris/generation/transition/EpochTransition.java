package art.arcane.iris.generation.transition;

import java.util.Optional;

/**
 * What generation reads about the boundary between terrain an earlier epoch generated and the epoch generating now.
 * World history owns the boundary and its saved terrain; generation only asks these questions of it.
 */
public interface EpochTransition {
    TransitionSpecification specification();

    boolean hasTransitionAtChunk(int chunkX, int chunkZ);

    boolean isHistoricalChunk(int chunkX, int chunkZ);

    boolean isHistoricalBlock(int blockX, int blockZ);

    boolean allowsNewDiscreteContentAt(int blockX, int blockZ);

    boolean allowsNewFootprint(int minimumX, int minimumZ, int maximumX, int maximumZ);

    BoundaryGeometryInfluence geometryAt(int blockX, int blockZ);

    TransitionColumn columnAt(int blockX, int blockZ);

    Optional<String> historicalPhysicalBiomeKeyAt(int blockX, int blockY, int blockZ);

    TransitionDisplacement displacement(TransitionDisplacement.Sources sources);
}
