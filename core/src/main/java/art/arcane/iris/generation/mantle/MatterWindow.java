package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;

/** What one mantle window generation carries from pass to pass: its writer, the chunks it left partial and the work it launched. */
final class MatterWindow {
    final int x;
    final int z;
    final boolean multicore;
    final ChunkContext context;
    final IrisComplex complex;
    final MantleWriter writer;
    final int writerAccessRadius;
    final LongOpenHashSet partialChunks;
    final List<MantleComponent> requiredComponents;
    final IrisEngine.GenerationRuntimeBinding generationRuntime;
    final MatterGenerator.SubmissionWindow submissions;
    boolean terrainOnAccess;
    List<MatterGenerator.MatterComponentTask> outstandingTasks;
    List<MatterGenerator.DeferredComponent> deferredComponents;

    MatterWindow(Request request, MantleWriter writer, int writerAccessRadius, LongOpenHashSet partialChunks,
                 List<MantleComponent> requiredComponents, IrisEngine.GenerationRuntimeBinding generationRuntime) {
        this.x = request.x();
        this.z = request.z();
        this.multicore = request.multicore();
        this.context = request.context();
        this.complex = request.complex();
        this.writer = writer;
        this.writerAccessRadius = writerAccessRadius;
        this.partialChunks = partialChunks;
        this.requiredComponents = requiredComponents;
        this.generationRuntime = generationRuntime;
        this.submissions = multicore && !MatterGenerator.DISPATCHER.ownsCurrentThread()
                ? new MatterGenerator.SubmissionWindow()
                : null;
    }

    boolean writable(int chunkX, int chunkZ) {
        return complex == null || complex.allowsMantleChunkWrite(chunkX, chunkZ);
    }

    void defer(MatterGenerator.DeferredComponent component) {
        if (deferredComponents == null) {
            deferredComponents = new ArrayList<>();
        }
        deferredComponents.add(component);
    }

    record Request(int x, int z, boolean multicore, ChunkContext context, IrisComplex complex) {
    }

    /** The components of one pass that run in this phase, with the chunk radius each must cover. */
    record PassComponents(MantleComponent[] enabled, int[] chunkRadii, int count) {
        boolean reaches(int index, int distanceX, int distanceZ) {
            int radius = chunkRadii[index];
            return distanceX <= radius && distanceZ <= radius;
        }

        boolean anyReaches(int distanceX, int distanceZ) {
            for (int index = 0; index < count; index++) {
                if (reaches(index, distanceX, distanceZ)) {
                    return true;
                }
            }
            return false;
        }

        boolean allReach(int distanceX, int distanceZ) {
            for (int index = 0; index < count; index++) {
                if (!reaches(index, distanceX, distanceZ)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** A chunk of the window a pass visits, with its distance from the window's centre. */
    record PassCell(int chunkX, int chunkZ, int distanceX, int distanceZ, long key) {
    }
}
