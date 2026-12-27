/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.memory.CaffeineParticipant;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.structure.placement.SharedAnswers;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/** The structures of one runtime, each kept as long as the chunks around it are likely to ask for it. */
final class StructureWorks {
    /** A key, its answer and the entry that holds both. */
    private static final long ENTRY_BYTES = 128L;

    private final EngineMantle engineMantle;
    private final StructureStartReach starts;
    private final Cache<ObjectContinuationBundle.PlacementKey, Known> known = Caffeine.newBuilder().maximumWeight(Long.MAX_VALUE)
            .weigher((ObjectContinuationBundle.PlacementKey key, Known answer) -> (int) Math.min(Integer.MAX_VALUE, answer.bytes())).build();
    private final SharedAnswers<ObjectContinuationBundle.PlacementKey, Known> answers = new SharedAnswers<>(known, Known::isFinal);
    /** Those that stand and what they weigh. Counted apart from the cache, which may hold none on a full heap. */
    private final LongAdder standing = new LongAdder();
    private final LongAdder standingBytes = new LongAdder();
    private final CaffeineParticipant retained = new CaffeineParticipant("Structures", () -> known, answers.meter(),
            () -> ChunksInFlight.bytes(standingBytes.sum(), standing.sum()));

    StructureWorks(EngineMantle engineMantle, StructureStartReach starts) {
        this.engineMantle = engineMantle;
        this.starts = starts;
        MemoryBudget.get().register(retained);
    }

    StructureStartReach starts() {
        return starts;
    }

    void close() {
        MemoryBudget.get().unregister(retained);
    }

    /** The structures that may have blocks in the chunk, in the order they are written; the same for every chunk two of them share. */
    List<StructureWork> in(int chunkX, int chunkZ) {
        List<StructureWork> found = new ArrayList<>();
        for (StructureStart start : starts.building(chunkX, chunkZ)) {
            StructureWork work = at(start);
            if (work != null) {
                found.add(work);
            }
        }
        return found;
    }

    /** Null when nothing stands there. The server thread never waits for a structure: it works out its own on land that is not final yet. */
    private StructureWork at(StructureStart start) {
        IrisComplex complex = engineMantle.getComplex();
        return answers.get(start.key(), complex == null || !complex.isPlatformMainThread(), () -> {
            long revision = ProvisionalSampling.revision();
            StructureWork work = workOf(start);
            long bytes = work == null ? 0L : work.heapBytes();
            if (work != null) {
                standing.increment();
                standingBytes.add(bytes);
            }
            return new Known(work, ProvisionalSampling.revision() == revision, ENTRY_BYTES + bytes);
        }).work();
    }

    private StructureWork workOf(StructureStart start) {
        try {
            return StructureWork.of(engineMantle, start);
        } catch (Throwable failure) {
            GenerationFailures.skipPlacement(failure, "structure", String.valueOf(start.placement().getStructures()), start.chunkX() << 4, -1, start.chunkZ() << 4, "none");
            return null;
        }
    }

    /**
     * @param work    null when nothing stands there
     * @param isFinal false when it was worked out before the rivers around it were known
     * @param bytes   about how much memory it takes
     */
    private record Known(StructureWork work, boolean isFinal, long bytes) {
    }
}
