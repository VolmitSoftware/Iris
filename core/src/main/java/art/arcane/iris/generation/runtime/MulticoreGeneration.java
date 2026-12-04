package art.arcane.iris.generation.runtime;

/**
 * Whether chunk generation may fan its stages and mantle components out across the burst pool. Live worlds generate
 * inline so players keep their cores; a pregeneration owns the machine and spreads the work, and the engine service
 * setting forces the same for every world.
 */
public final class MulticoreGeneration {
    private MulticoreGeneration() {
    }

    public static boolean appliesTo(Engine engine) {
        return decide(engine.getEnvironment().currentSettings().getPerformance().getEngineSVC().isForceMulticoreWrite(),
                engine.getPlatformHooks().isPregeneratorActive(engine));
    }

    static boolean decide(boolean forceMulticoreWrite, boolean pregeneratorActive) {
        return forceMulticoreWrite || pregeneratorActive;
    }
}
