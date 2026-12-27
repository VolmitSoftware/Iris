package art.arcane.iris.generation.stage;

import art.arcane.iris.integration.Identifier;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;

public class IrisCustomModifier extends EngineAssignedModifier<NativeBlockState> {
    /** Whole mantle sections, so no two tasks write into one. */
    private static final int LAYERS_PER_TASK = 64;

    public IrisCustomModifier(Engine engine) {
        super(engine, "Custom");
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        MantleChunk<Matter> mc = getEngine().getMantle().getMantle().useChunk(x >> 4, z >> 4);
        if (!mc.isFlagged(MantleFlag.CUSTOM_ACTIVE)) {
            mc.release();
            return;
        }

        int height = output.getHeight();
        BurstExecutor burst = MultiBurst.burst.burst(Math.ceilDiv(height, LAYERS_PER_TASK));
        burst.setMulticore(multicore);
        // complete() must run before release() even when queueing throws — detached burst
        // tasks must never write into a released chunk, and a lost permit wedges close().
        try {
            for (int lowest = 0; lowest < height; lowest += LAYERS_PER_TASK) {
                int first = lowest;
                int last = Math.min(height, first + LAYERS_PER_TASK);
                burst.queue(() -> {
                    for (int y = first; y < last; y++) {
                        modifyLayer(x, y, z, output, mc);
                    }
                });
            }
        } finally {
            try {
                burst.complete();
            } finally {
                mc.release();
            }
        }
    }

    private static void modifyLayer(int x, int y, int z, Hunk<NativeBlockState> output, MantleChunk<Matter> mc) {
        for (int rX = 0; rX < output.getWidth(); rX++) {
            for (int rZ = 0; rZ < output.getDepth(); rZ++) {
                NativeBlockState b = output.get(rX, y, rZ);
                if (b == null || !b.isCustom()) {
                    continue;
                }
                try {
                    String placementKey = b.deferredPlacementKey();
                    NativeBlockState baseState = b.placementBaseState();
                    if (placementKey == null || baseState == null) {
                        continue;
                    }

                    mc.getOrCreate(y >> 4)
                            .slice(Identifier.class)
                            .set(rX, y & 15, rZ, Identifier.fromString(placementKey));
                    output.set(rX, y, rZ, baseState);
                } catch (Throwable e) {
                    GenerationFailures.skipPlacement(e, "custom block", b.key(), x + rX, y, z + rZ, "none");
                }
            }
        }
    }
}
