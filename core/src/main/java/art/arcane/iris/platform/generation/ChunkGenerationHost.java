package art.arcane.iris.platform.generation;

import art.arcane.iris.world.history.GenerationHistory;
import org.jetbrains.annotations.Nullable;

/**
 * What the native generation policies read from the chunk generator a world runs on: its stage gate, its history,
 * whether it places structures, and the studio authoring layout it generates.
 */
public interface ChunkGenerationHost {
    GenerationStagePermit acquireGenerationStage(String operation);

    @Nullable
    GenerationHistory getGenerationHistory();

    boolean shouldGenerateStructures();

    boolean isJigsawStudioActive();

    boolean usesFlatStudioTerrain();

    int getAuthoringFloorY();

    int getAuthoringBaseHeight();
}
