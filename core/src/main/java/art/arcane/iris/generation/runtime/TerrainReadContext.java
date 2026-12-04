package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;

/**
 * Which terrain the calling thread may read from a complex, decided by the generation context bound to it. The
 * platform main thread never waits for terrain to generate, so it reads only ready terrain unless it is generating
 * the complex's own chunk in a real mode.
 */
final class TerrainReadContext {
    private TerrainReadContext() {
    }

    /** Whether the bound chunk context is generating the complex's natural terrain. */
    static boolean generatesNaturalTerrainOf(IrisComplex complex) {
        IrisContext context = IrisContext.get();
        return context != null && context.getChunkContext() != null
                && context.getChunkContext().getComplex() == complex
                && context.getChunkContext().isNaturalTerrain();
    }

    /**
     * Whether a column answers from natural terrain: the main thread never waits for a hydrology plan, so it reads the
     * terrain without planned water where none is ready.
     */
    static boolean answersFromNaturalTerrain(EnginePlatformHooks hooks, IrisComplex complex, int x, int z) {
        return hooks.isMainThread() && !complex.isHydrologyPlanned(x, z);
    }

    static boolean readsReadyTerrainOnly(Engine engine, IrisComplex complex) {
        if (!engine.getPlatformHooks().isMainThread()) {
            return false;
        }
        IrisContext context = IrisContext.get();
        if (context == null || context.getEngine() != engine) {
            return true;
        }
        ChunkContext chunk = context.getChunkContext();
        if (chunk != null) {
            return chunk.getComplex() != complex || chunk.isNaturalTerrain();
        }
        if (context.getGenerationSessionId() == 0L || engine.getComplex() != complex) {
            return true;
        }
        if (engine instanceof IrisEngine irisEngine && irisEngine.threadState.assembly() != null
                && irisEngine.threadState.assembly().mode == null) {
            return true;
        }
        return engine.getMode() == null;
    }
}
