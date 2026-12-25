package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.generation.stream.ProvisionalAnswerException;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.StructurePlacementGrid;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.volmlib.util.cache.CacheKey;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * The structure starts of an engine and the chunks each of them touches, read off the placement grids. Where a start
 * counts is up to its biome and the ground it finds, which takes the rivers around it, so both are worked out only once a
 * chunk that start could reach asks.
 */
final class StructureStartReach {
    private static final int AREA_BITS = 4;
    private static final int AREA_MASK = (1 << AREA_BITS) - 1;
    private static final long MAXIMUM_AREAS = 16_384L;

    private final Engine engine;
    private final int revision;
    private final long seed;
    private final ToIntFunction<IrisStructurePlacement> blocks;
    private final Footprints footprints;
    private final List<IrisStructurePlacement> placements = new ArrayList<>();
    private final Cache<Long, Start[]> areas = Caffeine.newBuilder().maximumSize(MAXIMUM_AREAS).build();
    private final int maximumChunks;

    /**
     * @param blocks     how far from its start a placement can reach at most
     * @param footprints what a start really touches
     */
    StructureStartReach(Engine engine, int revision, Collection<IrisStructurePlacement> placements,
                        ToIntFunction<IrisStructurePlacement> blocks, Footprints footprints) {
        this.engine = engine;
        this.revision = revision;
        this.seed = engine.getSeedManager().getMantle();
        this.blocks = blocks;
        this.footprints = footprints;
        int maximum = 0;
        for (IrisStructurePlacement placement : placements) {
            int chunks = chunks(placement);
            if (chunks > 0) {
                this.placements.add(placement);
                maximum = Math.max(maximum, chunks);
            }
        }
        this.maximumChunks = maximum;
    }

    int revision() {
        return revision;
    }

    /** The starts that touch the chunk, and the chunk's own when it touches anything. */
    List<DistantInvocation> touching(int chunkX, int chunkZ) {
        planTogether(chunkX, chunkZ);
        List<DistantInvocation> found = new ArrayList<>();
        forEachStart(chunkX, chunkZ, start -> {
            boolean own = start.chunkX == chunkX && start.chunkZ == chunkZ;
            ChunkArea widest = widest(start);
            ChunkArea exact = widest == null || !own && !widest.contains(chunkX, chunkZ) ? null : exact(start);
            if (exact != null && (own || exact.contains(chunkX, chunkZ))) {
                found.add(new DistantInvocation(start.chunkX, start.chunkZ, exact));
            }
        });
        return found;
    }

    boolean isTouched(int chunkX, int chunkZ) {
        return isAwaited(chunkX, chunkZ, (startX, startZ) -> false);
    }

    /** The lowest world height a start that touches the chunk builds at: {@link Integer#MAX_VALUE} without one, {@link Integer#MIN_VALUE} when unknown. */
    int lowestTouching(int chunkX, int chunkZ) {
        planTogether(chunkX, chunkZ);
        int[] lowest = {Integer.MAX_VALUE};
        forEachStart(chunkX, chunkZ, start -> {
            if (touches(start, chunkX, chunkZ)) {
                lowest[0] = Math.min(lowest[0], lowestY(start));
            }
        });
        return lowest[0];
    }

    private static int lowestY(Start start) {
        List<Footprint> footprints = start.footprints;
        return footprints == null ? Integer.MIN_VALUE : footprints.stream().mapToInt(Footprint::lowestY).min().orElse(Integer.MAX_VALUE);
    }

    /** Whether a start that touches the chunk is not built yet. */
    boolean isAwaited(int chunkX, int chunkZ, StartTest built) {
        boolean[] awaited = new boolean[1];
        forEachStart(chunkX, chunkZ, start -> awaited[0] = awaited[0]
                || !built.test(start.chunkX, start.chunkZ) && touches(start, chunkX, chunkZ));
        return awaited[0];
    }

    /** Finds out what every start touches that could reach one of the chunks, before they ask. */
    void plan(ChunkArea chunks, Consumer<Runnable> unknown) {
        forEachStart(chunks, start -> {
            if (start.footprints == null || start.exact == null && !start.footprints.isEmpty()) {
                unknown.accept(() -> {
                    ChunkArea widest = widest(start);
                    if (widest != null && widest.overlaps(chunks)) {
                        exact(start);
                    }
                });
            }
        });
    }

    /** What each start that touches one of the chunks touches in all, as far as it is known. */
    List<ChunkArea> reaching(ChunkArea chunks) {
        List<ChunkArea> found = new ArrayList<>();
        forEachStart(chunks, start -> {
            ChunkArea exact = start.exact;
            if (exact != null && exact.overlaps(chunks)) {
                found.add(exact);
            }
        });
        return found;
    }

    /** Finds out what the starts near the chunk touch. That takes a second or more for a town, and nothing waits for the others. */
    private void planTogether(int chunkX, int chunkZ) {
        List<Runnable> unknown = new ArrayList<>();
        forEachStart(chunkX, chunkZ, start -> {
            if (start.footprints == null) {
                unknown.add(() -> touches(start, chunkX, chunkZ));
            }
        });
        WorkAhead.find(engine, unknown);
    }

    private void forEachStart(int chunkX, int chunkZ, Consumer<Start> consumer) {
        forEachStart(ChunkArea.around(chunkX, chunkZ, 0), consumer);
    }

    /** Every start of the grids whose placements could reach one of the chunks. */
    private void forEachStart(ChunkArea chunks, Consumer<Start> consumer) {
        if (placements.isEmpty()) {
            return;
        }
        for (int areaX = (chunks.minX() - maximumChunks) >> AREA_BITS; areaX <= (chunks.maxX() + maximumChunks) >> AREA_BITS; areaX++) {
            for (int areaZ = (chunks.minZ() - maximumChunks) >> AREA_BITS; areaZ <= (chunks.maxZ() + maximumChunks) >> AREA_BITS; areaZ++) {
                for (Start start : areas.get(CacheKey.key(areaX, areaZ), this::scan)) {
                    if (start.possible.overlaps(chunks)) {
                        consumer.accept(start);
                    }
                }
            }
        }
    }

    private Start[] scan(long area) {
        int minX = CacheKey.keyX(area) << AREA_BITS;
        int minZ = CacheKey.keyZ(area) << AREA_BITS;
        Long2IntOpenHashMap found = new Long2IntOpenHashMap();
        for (IrisStructurePlacement placement : placements) {
            int chunks = chunks(placement);
            StructurePlacementGrid.forEachStart(placement, minX, minZ, minX | AREA_MASK, minZ | AREA_MASK, seed,
                    (chunkX, chunkZ) -> found.mergeInt(CacheKey.key(chunkX, chunkZ), chunks, Math::max));
        }
        Start[] starts = new Start[found.size()];
        int index = 0;
        for (Long2IntMap.Entry entry : found.long2IntEntrySet()) {
            starts[index++] = new Start(CacheKey.keyX(entry.getLongKey()), CacheKey.keyZ(entry.getLongKey()), entry.getIntValue());
        }
        return starts;
    }

    private boolean touches(Start start, int chunkX, int chunkZ) {
        ChunkArea widest = widest(start);
        ChunkArea exact = widest == null || !widest.contains(chunkX, chunkZ) ? null : exact(start);
        return exact != null && exact.contains(chunkX, chunkZ);
    }

    /** The most the start may touch, null when it touches nothing. */
    private ChunkArea widest(Start start) {
        if (start.footprints == null) {
            List<Footprint> footprints = settled(start, () -> footprints(start));
            if (footprints == null) {
                return start.possible;
            }
            start.footprints = footprints;
        }
        return union(start.footprints, Footprint::widest);
    }

    /** Null only when the start turned out to touch nothing since its widest area was asked for. */
    private ChunkArea exact(Start start) {
        if (start.exact == null) {
            List<Footprint> footprints = start.footprints;
            if (footprints == null) {
                return start.possible;
            }
            ChunkArea exact = settled(start, () -> union(footprints, Footprint::exact));
            if (exact == null) {
                return union(footprints, Footprint::widest);
            }
            start.exact = exact;
        }
        return start.exact;
    }

    private List<Footprint> footprints(Start start) {
        List<Footprint> found = new ArrayList<>();
        for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(engine, start.chunkX, start.chunkZ,
                candidate -> chunks(candidate) > 0)) {
            Footprint footprint = footprints.of(placement, start.chunkX, start.chunkZ,
                    ChunkArea.around(start.chunkX, start.chunkZ, chunks(placement)));
            if (footprint != null) {
                found.add(footprint);
            }
        }
        return List.copyOf(found);
    }

    private static ChunkArea union(List<Footprint> footprints, Function<Footprint, ChunkArea> area) {
        return footprints.stream().map(area).reduce(ChunkArea::union).orElse(null);
    }

    /**
     * Null for an answer that is not final. It is not kept, and the farthest the start could reach stands in for it: a
     * chunk that counted too few starts would miss what they write.
     */
    private static <T> T settled(Start start, Supplier<T> answer) {
        long revision = ProvisionalSampling.revision();
        int reach = start.possible.maxX() - start.chunkX;
        try (GenerationMeter.Section ignored = GenerationMeter.plan(start.chunkX, start.chunkZ, reach)) {
            T value = answer.get();
            return ProvisionalSampling.revision() == revision ? value : null;
        } catch (ProvisionalAnswerException notFinal) {
            return null;
        }
    }

    private int chunks(IrisStructurePlacement placement) {
        return placement.getDistribution() == null ? 0 : Math.ceilDiv(blocks.applyAsInt(placement), 16);
    }

    @FunctionalInterface
    interface Footprints {
        /**
         * What the placement touches when it starts in the chunk, null for nothing.
         *
         * @param possible all it could reach, whatever it draws
         */
        Footprint of(IrisStructurePlacement placement, int chunkX, int chunkZ, ChunkArea possible);
    }

    /** The chunks a structure reads, writes or clears something in. */
    interface Footprint {
        /** At least all of them, known without another look at the terrain. */
        ChunkArea widest();

        ChunkArea exact();

        /** The lowest world height it builds at, {@link Integer#MIN_VALUE} when only its blocks tell. */
        default int lowestY() {
            return Integer.MIN_VALUE;
        }

        static Footprint of(ChunkArea area) {
            return new Footprint() {
                @Override
                public ChunkArea widest() {
                    return area;
                }

                @Override
                public ChunkArea exact() {
                    return area;
                }
            };
        }
    }

    @FunctionalInterface
    interface StartTest {
        boolean test(int chunkX, int chunkZ);
    }

    private static final class Start {
        private final int chunkX;
        private final int chunkZ;
        private final ChunkArea possible;
        private volatile List<Footprint> footprints;
        private volatile ChunkArea exact;

        private Start(int chunkX, int chunkZ, int possibleChunks) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.possible = ChunkArea.around(chunkX, chunkZ, possibleChunks);
        }
    }
}
