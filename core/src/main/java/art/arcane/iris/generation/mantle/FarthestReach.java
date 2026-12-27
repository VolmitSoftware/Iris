package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.decoration.IrisHeadroom;
import art.arcane.iris.generation.procedural.PooledVariant;
import art.arcane.iris.generation.procedural.VariantSize;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The farthest reach of any of many objects. Of the recipes only those are baked that may decide it: those whose
 * largest possible size gets more chunks away than all that were baked before them.
 */
final class FarthestReach {
    private static final int LARGE_REACH = 128;

    /** How far an object of an extent reaches the way it is placed. */
    @FunctionalInterface
    interface Placed {
        PlacementReach of(PlacementReach.Extent extent);
    }

    private final IrisData data;
    private final Map<Object, Named> named = new LinkedHashMap<>();

    FarthestReach(IrisData data) {
        this.data = data;
    }

    /** Counts every object the placement picks from. */
    void add(IrisObjectPlacement placement, Placed placed) {
        for (String key : placement.getPlace()) {
            if (key != null) {
                named.computeIfAbsent(key, ignored -> new Named(reach -> objects(key, reach))).placed.add(placed);
            }
        }
    }

    /** Counts every size the recipes of the placement are grown to in the rooms it allows. */
    void addInRooms(IrisObjectPlacement placement, Placed placed) {
        IrisHeadroom headroom = placement.getHeadroom();
        for (String key : placement.getPlace()) {
            named.computeIfAbsent(new Rooms(key, headroom), ignored -> new Named(reach -> variants(data.roomVariants(key, headroom::allows), key, reach))).placed.add(placed);
        }
    }

    /** None of them reaches farther than this, which is known without baking any. */
    PlacementReach most(Engine engine) {
        return most(candidates(engine));
    }

    /** How far they reach, or {@code least} where that is farther: right in chunks, and never too little in blocks. */
    PlacementReach find(Engine engine, PlacementReach least) {
        ArrayDeque<Candidate> left = new ArrayDeque<>(candidates(engine).stream()
                .sorted(Comparator.comparingInt((Candidate candidate) -> candidate.most.horizontal()).reversed()).toList());
        PlacementReach farthest = least;
        // The first ones baked usually decide it, so few are tried at once until it is clear they do not.
        for (int together = 1; !left.isEmpty() && left.peek().most.chunks() > farthest.chunks(); together *= 2) {
            List<Candidate> next = new ArrayList<>();
            while (next.size() < together && !left.isEmpty() && left.peek().most.chunks() > farthest.chunks()) {
                next.add(left.poll());
            }
            WorkAhead.find(engine, next.stream().<Runnable>map(candidate -> candidate::exact).toList());
            for (Candidate candidate : next) {
                farthest = farthest.union(candidate.exact());
            }
        }
        return farthest.union(most(left));
    }

    private List<Candidate> candidates(Engine engine) {
        WorkAhead.find(engine, named.values().stream().<Runnable>map(objects -> objects::candidates).toList());
        return named.values().stream().flatMap(objects -> objects.candidates().stream()).toList();
    }

    private static PlacementReach most(Collection<Candidate> candidates) {
        PlacementReach most = PlacementReach.NONE;
        for (Candidate candidate : candidates) {
            most = most.union(candidate.most);
        }
        return most;
    }

    private List<Candidate> objects(String key, Placed reach) {
        List<PooledVariant> variants = data.pooledVariants(key);
        if (!variants.isEmpty()) {
            return variants(variants, key, reach);
        }
        IrisObject saved = data.getObjectLoader().load(key);
        PlacementReach exact = saved == null ? PlacementReach.NONE : reach.of(PlacementReach.Extent.of(saved));
        return List.of(new Candidate(key, exact, () -> exact));
    }

    private List<Candidate> variants(List<PooledVariant> variants, String key, Placed reach) {
        return variants.stream().map(variant -> new Candidate(key,
                // Whether it only turns by quarters shows once it is baked.
                orNone(() -> of(variant.largest(), size -> reach.of(PlacementReach.Extent.of(size, false)).union(reach.of(PlacementReach.Extent.of(size, true))))),
                () -> of(variant.size(), size -> reach.of(PlacementReach.Extent.of(size, size.shaped()))))).toList();
    }

    private static PlacementReach of(Optional<VariantSize> size, Function<VariantSize, PlacementReach> reach) {
        return size.map(reach).orElse(PlacementReach.NONE);
    }

    /** An object that can not be read or baked is reported and reaches nowhere. */
    private static PlacementReach orNone(Supplier<PlacementReach> reach) {
        try {
            return reach.get();
        } catch (Throwable e) {
            GenerationFailures.rethrowEngineFailure(e);
            IrisLogging.reportError(e);
            return PlacementReach.NONE;
        }
    }

    /** One key in the rooms a placement allows. */
    private record Rooms(String key, IrisHeadroom headroom) {
    }

    /** What a key names and every way it is placed. */
    private static final class Named {
        private final Function<Placed, List<Candidate>> measure;
        private final List<Placed> placed = new ArrayList<>();
        private volatile List<Candidate> candidates;

        private Named(Function<Placed, List<Candidate>> measure) {
            this.measure = measure;
        }

        List<Candidate> candidates() {
            List<Candidate> known = candidates;
            if (known == null) {
                known = measured();
                candidates = known;
            }
            return known;
        }

        private List<Candidate> measured() {
            try {
                return measure.apply(this::reach);
            } catch (Throwable e) {
                GenerationFailures.rethrowEngineFailure(e);
                IrisLogging.reportError(e);
                return List.of();
            }
        }

        private PlacementReach reach(PlacementReach.Extent extent) {
            PlacementReach reach = PlacementReach.NONE;
            for (Placed way : placed) {
                reach = reach.union(way.of(extent));
            }
            return reach;
        }
    }

    /** An object that may reach the farthest: no farther than {@code most}, and how far when it is measured. */
    private final class Candidate {
        private final String key;
        private final PlacementReach most;
        private final Supplier<PlacementReach> measure;
        private volatile PlacementReach exact;

        private Candidate(String key, PlacementReach most, Supplier<PlacementReach> measure) {
            this.key = key;
            this.most = most;
            this.measure = measure;
        }

        PlacementReach exact() {
            PlacementReach known = exact;
            if (known == null) {
                known = orNone(measure);
                if (known.horizontal() > LARGE_REACH) {
                    IrisLogging.warnOnce(data.onceKey("object-reach", key), "Object " + key
                            + " has a large placement reach (" + known.horizontal() + " blocks) and may increase memory usage!");
                }
                exact = known;
            }
            return known;
        }
    }
}
