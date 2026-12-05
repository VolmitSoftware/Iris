package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.runtime.EngineBiomeQueries;
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.iris.structure.object.PlacementWorld;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;

/**
 * Everything structure placement, location and native structure policy ask of the world they work in: the terrain
 * and biome queries, placement answers and the platform's structure registry. Caches in these packages key on the
 * world object itself, because what they hold depends on that world's dimension and lives as long as it does.
 */
public interface StructureWorld extends PlacementWorld, EngineBiomeQueries {
    PlatformStructureHooks structureHooks();

    NativeWorld requirePlatformWorld(String needer);

    boolean isClosed();

    int getCacheID();
}
