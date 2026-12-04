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
    public IrisCustomModifier(Engine engine) {
        super(engine, "Custom");
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        MantleChunk<Matter> mantleChunk = getEngine().getMantle().getMantle().useChunk(x >> 4, z >> 4);
        if (!mantleChunk.isFlagged(MantleFlag.CUSTOM_ACTIVE)) {
            mantleChunk.release();
            return;
        }

        BurstExecutor burst = MultiBurst.burst.burst(output.getHeight());
        burst.setMulticore(multicore);
        // complete() must run before release() even when queueing throws — detached burst
        // tasks must never write into a released chunk, and a lost permit wedges close().
        try {
            for (int y = 0; y < output.getHeight(); y++) {
                int finalY = y;
                burst.queue(() -> {
                    for (int localX = 0; localX < output.getWidth(); localX++) {
                        for (int localZ = 0; localZ < output.getDepth(); localZ++) {
                            NativeBlockState state = output.get(localX, finalY, localZ);
                            if (state == null || !state.isCustom()) {
                                continue;
                            }
                            try {
                                String placementKey = state.deferredPlacementKey();
                                NativeBlockState baseState = state.placementBaseState();
                                if (placementKey == null || baseState == null) {
                                    continue;
                                }

                                mantleChunk.getOrCreate(finalY >> 4)
                                        .slice(Identifier.class)
                                        .set(localX, finalY & 15, localZ, Identifier.fromString(placementKey));
                                output.set(localX, finalY, localZ, baseState);
                            } catch (Exception e) {
                                GenerationFailures.skipPlacement(e, "custom block", state.key(), x + localX, finalY, z + localZ, "none");
                            }
                        }
                    }
                });
            }
        } finally {
            try {
                burst.complete();
            } finally {
                mantleChunk.release();
            }
        }
    }
}
