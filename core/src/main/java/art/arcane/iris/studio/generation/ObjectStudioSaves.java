package art.arcane.iris.studio.generation;

import art.arcane.iris.generation.runtime.Engine;

/**
 * Where an Object Studio hands the world it lays out and the tile data its chunks could not carry, so the platform
 * can restore tiles as chunks load and save edited cells back to the pack.
 */
public interface ObjectStudioSaves {
    void register(Engine engine, ObjectStudioGenerator generator);

    void queueTiles(Engine engine, ObjectStudioGenerator.ChunkTiles tiles);
}
