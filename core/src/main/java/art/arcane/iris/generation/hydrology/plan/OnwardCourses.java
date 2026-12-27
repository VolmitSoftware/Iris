package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How the rivers of a window run on beyond its border in its own view, down to the water they end in. A neighbour sees other ground at its
 * rim and may send the same water another way, so only the window a river comes from knows its whole course.
 */
public record OnwardCourses(List<Reach> reaches, List<Pond> ponds) {
    public static final OnwardCourses NONE = new OnwardCourses(List.of(), List.of());

    public OnwardCourses {
        reaches = List.copyOf(reaches);
        ponds = List.copyOf(ponds);
    }

    static OnwardCourses of(WindowKey key, List<Reach> seen, List<Pond> seenPonds) {
        Map<Long, Reach> byId = new HashMap<>();
        for (Reach reach : seen) {
            byId.put(reach.id(), reach);
        }
        View view = new View(key, byId, seenPonds, new LinkedHashMap<>(), new LinkedHashMap<>());
        for (Reach river : seen) {
            if (key.equals(WindowKey.owning(river))) {
                view.follow(view.after(river));
            }
        }
        for (Pond pond : seenPonds) {
            if (key.equals(WindowKey.owning(pond))) {
                view.follow(byId.get(pond.outletReachId()));
            }
        }
        return new OnwardCourses(List.copyOf(view.reaches().values()), List.copyOf(view.ponds().values()));
    }

    public static boolean endsIn(Reach reach, Pond pond) {
        int last = reach.xs().length - 1;
        return pond.mask().contains(Math.round(reach.xs()[last]), Math.round(reach.zs()[last]));
    }

    public Reach reach(long id) {
        for (Reach reach : reaches) {
            if (reach.id() == id) {
                return reach;
            }
        }
        return null;
    }

    /** The pond beyond the border a river ends in. */
    public Pond pondAt(Reach river) {
        for (Pond pond : ponds) {
            if (river.downstreamId() == 0L && endsIn(river, pond)) {
                return pond;
            }
        }
        return null;
    }

    /** The stretch that follows a river beyond the border, through a pond if it enters one. */
    public Reach after(Reach river) {
        Pond pond = pondAt(river);
        return reach(pond == null ? river.downstreamId() : pond.outletReachId());
    }

    public long retainedBytes() {
        long bytes = HeapBytes.object(HeapBytes.references(2L)) + HeapBytes.list(reaches.size()) + HeapBytes.list(ponds.size());
        for (Reach reach : reaches) {
            bytes += reach.retainedBytes();
        }
        for (Pond pond : ponds) {
            bytes += pond.retainedBytes();
        }
        return bytes;
    }

    private record View(WindowKey key, Map<Long, Reach> byId, List<Pond> seenPonds, Map<Long, Reach> reaches, Map<Long, Pond> ponds) {
        private void follow(Reach start) {
            Reach next = start;
            while (next != null && !key.equals(WindowKey.owning(next)) && reaches.putIfAbsent(next.id(), next) == null) {
                next = after(next);
            }
        }

        private Reach after(Reach river) {
            if (river.downstreamId() != 0L) {
                return byId.get(river.downstreamId());
            }
            Reach outlet = null;
            for (Pond pond : seenPonds) {
                if (endsIn(river, pond) && !key.equals(WindowKey.owning(pond))) {
                    ponds.put(pond.id(), pond);
                    outlet = byId.get(pond.outletReachId());
                }
            }
            return outlet;
        }
    }
}
