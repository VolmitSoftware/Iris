package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.OnwardCourses;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Leads rivers on where they leave their window and the next one does not plan the stretch that follows: along the course their own window
 * saw, down to its water or into a river planned there. Depends only on the windows around the river, in no order.
 */
public final class SeamRivers {
    /** How far a bigger river may stand above one that ends in it. */
    private static final int BACKWATER = 3;
    /** A river narrower than this share of another is no end for it. */
    private static final double SIMILAR = 0.6D;

    /** A stretch stays inside a square of this size, and what enters one may lower it to its end. */
    private static final float STRETCH = 256f;
    private static final float SPACING = 2f;

    // Adjacent chunks ask about the same immutable pairs. A collision only costs a fresh search.
    private static final AtomicReferenceArray<Contact> CONTACTS = new AtomicReferenceArray<>(512);

    private final Map<WindowKey, IndexedWindow> windows = new HashMap<>();
    private final Map<Long, Reach> reaches = new LinkedHashMap<>();
    private final Map<Long, Pond> ponds = new LinkedHashMap<>();
    private final int seaLevel;

    private SeamRivers(Collection<IndexedWindow> windows, int seaLevel) {
        for (IndexedWindow window : windows) {
            this.windows.put(window.plan().key(), window);
        }
        this.seaLevel = seaLevel;
    }

    /** The windows, with the missing stretches of the rivers near the area added to them. */
    public static List<IndexedWindow> join(List<IndexedWindow> windows, int seaLevel, float minX, float minZ, float maxX, float maxZ) {
        SeamRivers seams = new SeamRivers(windows, seaLevel);
        float[] area = {minX - STRETCH, minZ - STRETCH, maxX + STRETCH, maxZ + STRETCH};
        List<Torn> torn = new ArrayList<>(0);
        for (IndexedWindow window : windows) {
            seams.tear(window, area, torn);
        }
        torn.sort(Comparator.comparingInt(Torn::wz).thenComparingInt(Torn::wx));
        for (Torn seam : torn) {
            seams.leadOn(seam);
        }
        return seams.reaches.isEmpty() && seams.ponds.isEmpty() ? windows : seams.joined(windows);
    }

    /** Finds the rivers of a window whose next stretch, end pond or pond outlet the next window does not plan. */
    private void tear(IndexedWindow window, float[] area, List<Torn> torn) {
        OnwardCourses onward = window.plan().onward();
        for (Reach river : window.index().leaving()) {
            Reach next = onward.reach(river.downstreamId());
            if (next != null && missing(next) && (near(river, area) || nearCourse(onward, next, area))) {
                torn.add(new Torn(window, river, next));
            }
        }
        for (Pond pond : window.index().spilling()) {
            Reach outlet = onward.reach(pond.outletReachId());
            if (outlet != null && missing(outlet) && nearCourse(onward, outlet, area)) {
                torn.add(new Torn(window, null, outlet));
            }
        }
        for (Pond pond : onward.ponds()) {
            if (missing(pond) && (near(pond.mask(), area) || nearCourse(onward, onward.reach(pond.outletReachId()), area))) {
                for (Reach river : window.plan().reaches()) {
                    if (onward.pondAt(river) == pond) {
                        torn.add(new Torn(window, river, null));
                    }
                }
            }
        }
    }

    private static boolean nearCourse(OnwardCourses onward, Reach start, float[] area) {
        Set<Long> seen = new HashSet<>();
        for (Reach reach = start; reach != null && seen.add(reach.id()); reach = onward.after(reach)) {
            if (near(reach, area)) {
                return true;
            }
        }
        return false;
    }

    private static boolean near(PondMask mask, float[] area) {
        return mask.originX() - mask.step() <= area[2] && mask.originX() + mask.width() * mask.step() >= area[0]
                && mask.originZ() - mask.step() <= area[3] && mask.originZ() + mask.depth() * mask.step() >= area[1];
    }

    private static boolean near(Reach reach, float[] area) {
        float[] box = box(reach);
        return box[0] <= area[2] && box[2] >= area[0] && box[1] <= area[3] && box[3] >= area[1];
    }

    private boolean missing(Reach reach) {
        IndexedWindow home = windows.get(WindowKey.owning(reach));
        return home != null && home.index().reach(reach.id()) == null;
    }

    private boolean missing(Pond pond) {
        IndexedWindow home = windows.get(WindowKey.owning(pond));
        return home != null && home.plan().ponds().stream().noneMatch(owned -> owned.id() == pond.id());
    }

    private void leadOn(Torn seam) {
        OnwardCourses onward = seam.window().plan().onward();
        Set<Long> course = new HashSet<>();
        Reach from = seam.next() == null ? null : seam.river();
        Reach next = seam.next() == null ? enter(onward, seam.river(), course) : seam.next();
        while (next != null && missing(next) && course.add(next.id())) {
            Meeting meeting = meeting(next, course);
            if (meeting != null) {
                Reach last = meeting.point() == 0 ? from : cut(next, meeting.point());
                if (last != null) {
                    Reach river = meeting.river();
                    reaches.put(last.id(), ending(meeting.head() ? reaching(last, river.xs()[0], river.zs()[0]) : last, meeting));
                }
                return;
            }
            reaches.put(next.id(), next);
            boolean ends = onward.pondAt(next) != null;
            from = ends ? null : next;
            next = ends ? enter(onward, next, course) : onward.reach(next.downstreamId());
        }
    }

    /** Leads a river into the pond it ends in, or into a river planned in its place. Returns the outlet to go on with, or null. */
    private Reach enter(OnwardCourses onward, Reach river, Set<Long> course) {
        Pond pond = onward.pondAt(river);
        if (!missing(pond)) {
            return null;
        }
        Meeting planned = plannedIn(pond, river, course);
        if (planned != null) {
            Reach last = reaching(river, planned.river().xs()[planned.point()], planned.river().zs()[planned.point()]);
            reaches.put(last.id(), ending(last, planned));
            return null;
        }
        ponds.put(pond.id(), pond);
        return onward.reach(pond.outletReachId());
    }

    /** The nearest point of a river that is planned where a pond would stand and that lies low enough to take in another. */
    private Meeting plannedIn(Pond pond, Reach river, Set<Long> course) {
        PondMask mask = pond.mask();
        List<Reach> candidates = new ArrayList<>();
        for (IndexedWindow window : windows.values()) {
            window.index().reachesIn(mask.originX(), mask.originZ(), mask.originX() + mask.width() * mask.step(),
                    mask.originZ() + mask.depth() * mask.step(), candidates);
        }
        candidates.removeIf(candidate -> candidate == river || feeds(candidate, course) || feeds(candidate, Set.of(river.id())));
        candidates.sort(Comparator.comparingLong(Reach::id));
        int last = river.xs().length - 1;
        Meeting found = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Reach candidate : candidates) {
            for (int point = 0; point < candidate.xs().length; point++) {
                float x = candidate.xs()[point];
                float z = candidate.zs()[point];
                double apart = Math.hypot(x - river.xs()[last], z - river.zs()[last]);
                if (apart < nearest && candidate.grade()[point] <= river.grade()[last] + BACKWATER && mask.contains(Math.round(x), Math.round(z))) {
                    nearest = apart;
                    found = new Meeting(candidate, point, candidate.grade()[point], false);
                }
            }
        }
        return found;
    }

    private static Reach reaching(Reach reach, float x, float z) {
        int points = reach.xs().length;
        float fromX = reach.xs()[points - 1];
        float fromZ = reach.zs()[points - 1];
        int added = Math.max(1, Math.round((float) Math.hypot(x - fromX, z - fromZ) / SPACING));
        float[] xs = Arrays.copyOf(reach.xs(), points + added);
        float[] zs = Arrays.copyOf(reach.zs(), points + added);
        int[] grade = Arrays.copyOf(reach.grade(), points + added);
        float[] halfWidth = Arrays.copyOf(reach.halfWidth(), points + added);
        float[] depth = Arrays.copyOf(reach.depth(), points + added);
        ReachStyle[] style = Arrays.copyOf(reach.style(), points + added);
        for (int step = 1; step <= added; step++) {
            int point = points - 1 + step;
            xs[point] = fromX + (x - fromX) * step / added;
            zs[point] = fromZ + (z - fromZ) * step / added;
            grade[point] = grade[points - 1];
            halfWidth[point] = halfWidth[points - 1];
            depth[point] = depth[points - 1];
            style[point] = style[points - 1];
        }
        return new Reach(reach.id(), reach.tier(), 0L, xs, zs, grade, halfWidth, depth, style, reach.catchment(), reach.straightFalls(),
                reach.sourceCatchment());
    }

    /** Where a stretch first lies in the water of a planned river that does not feed it, or first touches the head of a wider one. */
    private Meeting meeting(Reach next, Set<Long> course) {
        List<Reach> candidates = new ArrayList<>();
        float[] box = box(next);
        for (IndexedWindow window : windows.values()) {
            window.index().reachesIn(box[0], box[1], box[2], box[3], candidates);
        }
        candidates.removeIf(candidate -> feeds(candidate, course));
        candidates.sort(Comparator.comparingLong(Reach::id));
        // Only an earlier point can beat a previous candidate. The first id wins equal points.
        Meeting first = null;
        int before = next.xs().length;
        for (Reach candidate : candidates) {
            Meeting meeting = firstMeeting(next, candidate, before);
            if (meeting != null) {
                first = meeting;
                before = meeting.point();
                if (before == 0) {
                    break;
                }
            }
        }
        return first;
    }

    private static Meeting firstMeeting(Reach river, Reach other, int before) {
        int slot = (31 * System.identityHashCode(river) + System.identityHashCode(other)) & (CONTACTS.length() - 1);
        Contact contact = CONTACTS.get(slot);
        int start = 0;
        if (contact != null && contact.from.get() == river && contact.to.get() == other) {
            if (contact.point >= before) {
                return null;
            }
            if (contact.found) {
                return new Meeting(other, contact.point, contact.level, contact.head);
            }
            start = contact.point;
        }
        for (int point = start; point < before; point++) {
            Meeting meeting = meeting(river, point, other);
            if (meeting != null) {
                CONTACTS.set(slot, new Contact(new WeakReference<>(river), new WeakReference<>(other), point, true, meeting.level(), meeting.head()));
                return meeting;
            }
        }
        // A different set of windows may require searching the rest of this river later.
        CONTACTS.set(slot, new Contact(new WeakReference<>(river), new WeakReference<>(other), before, false, 0, false));
        return null;
    }

    // A window's reaches must be collectible when it is evicted. Replanned rivers can reuse ids.
    private record Contact(WeakReference<Reach> from, WeakReference<Reach> to, int point, boolean found, int level, boolean head) {
    }

    private boolean feeds(Reach river, Set<Long> course) {
        Set<Long> seen = new HashSet<>();
        for (Reach reach = river; reach != null && seen.add(reach.id()); ) {
            long next = following(reach);
            if (course.contains(next)) {
                return true;
            }
            reach = planned(next);
        }
        return false;
    }

    private long following(Reach reach) {
        if (reach.downstreamId() != 0L) {
            return reach.downstreamId();
        }
        IndexedWindow home = windows.get(WindowKey.owning(reach));
        if (home != null) {
            for (Pond pond : home.plan().ponds()) {
                if (OnwardCourses.endsIn(reach, pond)) {
                    return pond.outletReachId();
                }
            }
        }
        return 0L;
    }

    private Reach planned(long id) {
        for (IndexedWindow window : windows.values()) {
            Reach reach = window.index().reach(id);
            if (reach != null) {
                return reach;
            }
        }
        return null;
    }

    private static Meeting meeting(Reach river, int point, Reach other) {
        float x = river.xs()[point];
        float z = river.zs()[point];
        double nearest = Double.POSITIVE_INFINITY;
        double width = 0D;
        int level = 0;
        boolean head = false;
        for (int segment = 0; segment + 1 < other.xs().length; segment++) {
            double dx = other.xs()[segment + 1] - other.xs()[segment];
            double dz = other.zs()[segment + 1] - other.zs()[segment];
            double length = dx * dx + dz * dz;
            double t = length == 0D ? 0D : Math.clamp(((x - other.xs()[segment]) * dx + (z - other.zs()[segment]) * dz) / length, 0D, 1D);
            double apart = Math.hypot(x - other.xs()[segment] - t * dx, z - other.zs()[segment] - t * dz);
            if (apart < nearest) {
                nearest = apart;
                width = other.halfWidth()[segment] + t * (other.halfWidth()[segment + 1] - other.halfWidth()[segment]);
                level = other.grade()[t < 0.5D ? segment : segment + 1];
                head = segment == 0 && t == 0D;
            }
        }
        double own = river.halfWidth()[point];
        int above = level - river.grade()[point];
        if (nearest <= Math.max(own, width)) {
            return (width >= own ? above <= BACKWATER : above < 0 && width >= SIMILAR * own) ? new Meeting(other, point, level, false) : null;
        }
        return head && width >= own && nearest <= own + width && above <= BACKWATER ? new Meeting(other, point, level, true) : null;
    }

    private Reach ending(Reach reach, Meeting meeting) {
        int end = reach.grade()[reach.grade().length - 1];
        if (meeting.level() > end) {
            return reach.grade()[0] < meeting.level() ? reach : LinkBlend.backwater(reach, meeting.level(), seaLevel);
        }
        return LinkBlend.settleInto(reach, new LinkBlend.Junction(meeting.level(), true), List.of(LinkBlend.footprint(meeting.river())), List.of(), seaLevel);
    }

    private static Reach cut(Reach reach, int last) {
        int points = last + 1;
        int falls = 0;
        while (falls < reach.straightFalls().length && reach.straightFalls()[falls] < last) {
            falls++;
        }
        ReachStyle[] style = Arrays.copyOf(reach.style(), points);
        return new Reach(reach.id(), reach.tier(), 0L, Arrays.copyOf(reach.xs(), points), Arrays.copyOf(reach.zs(), points),
                Arrays.copyOf(reach.grade(), points), Arrays.copyOf(reach.halfWidth(), points), Arrays.copyOf(reach.depth(), points), style,
                reach.catchment(), Arrays.copyOf(reach.straightFalls(), falls), reach.sourceCatchment());
    }

    private static float[] box(Reach reach) {
        float[] box = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (int point = 0; point < reach.xs().length; point++) {
            float half = reach.halfWidth()[point];
            box[0] = Math.min(box[0], reach.xs()[point] - half);
            box[1] = Math.min(box[1], reach.zs()[point] - half);
            box[2] = Math.max(box[2], reach.xs()[point] + half);
            box[3] = Math.max(box[3], reach.zs()[point] + half);
        }
        return box;
    }

    private List<IndexedWindow> joined(List<IndexedWindow> around) {
        List<IndexedWindow> joined = new ArrayList<>(around.size());
        for (IndexedWindow window : around) {
            WindowPlan plan = window.plan();
            List<Reach> all = new ArrayList<>(plan.reaches());
            boolean changed = all.removeIf(reach -> reaches.containsKey(reach.id()));
            for (Reach reach : reaches.values()) {
                changed |= plan.key().equals(WindowKey.owning(reach)) && all.add(reach);
            }
            List<Pond> morePonds = ponds.values().stream().filter(pond -> plan.key().equals(WindowKey.owning(pond))).toList();
            if (!changed && morePonds.isEmpty()) {
                joined.add(window);
                continue;
            }
            List<Pond> water = new ArrayList<>(plan.ponds());
            water.addAll(morePonds);
            joined.add(IndexedWindow.of(new WindowPlan(plan.key(), all, water, plan.caves(), plan.onward())));
        }
        return joined;
    }

    /** A river of a window and the next stretch that no window plans. The river is null if a pond drains there, the stretch if a pond follows. */
    private record Torn(IndexedWindow window, Reach river, Reach next) {
        private int wx() {
            return window.plan().key().wx();
        }

        private int wz() {
            return window.plan().key().wz();
        }
    }

    /**
     * @param point the point of the stretch that comes in, or of the planned river if that lies in a pond
     * @param head whether the stretch only touches the water where the planned river starts
     */
    private record Meeting(Reach river, int point, int level, boolean head) {
    }
}
