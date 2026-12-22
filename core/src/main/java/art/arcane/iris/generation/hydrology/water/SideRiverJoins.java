package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.WindowKey;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lets a contour side river join where it first touches the river it drains into. Drainage cells often run beside each other for a while
 * before they meet, which draws a side river that hugs its receiver, leaves it again and hooks back. Such a river ends at the first
 * touch, and the receiver is split there so the join is a confluence like any other.
 */
final class SideRiverJoins {
    private static final int MIN_POINTS = 3;
    private static final int MIN_LANDING = 2;
    private static final int PIECES_ABOVE = 3;
    private static final float CLEAN_JOIN = 8f;
    private static final float CLEAN_JOIN_PER_REACH = 1.5f;
    private static final long SALT_JOIN = 0x4a4f494e53L;

    private final List<ReachDraft> drafts;
    private final List<Integer> downstream;

    private SideRiverJoins(List<ReachDraft> drafts, int[] downstream) {
        this.drafts = drafts;
        this.downstream = new ArrayList<>(downstream.length);
        for (int target : downstream) {
            this.downstream.add(target);
        }
    }

    /** Joins side rivers early, appending the lower parts of split rivers to {@code drafts}, and returns where every draft now drains. */
    static int[] join(List<ReachDraft> drafts, int[] downstream) {
        SideRiverJoins joins = new SideRiverJoins(drafts, downstream);
        for (int junction = 0; junction < downstream.length; junction++) {
            joins.joinFeedersOf(junction);
        }
        return joins.downstream.stream().mapToInt(Integer::intValue).toArray();
    }

    private void joinFeedersOf(int junction) {
        List<Integer> feeders = feeders(junction);
        if (feeders.size() < 2) {
            return;
        }
        int main = largest(feeders);
        List<Integer> course = course(main, junction);
        for (int feeder : feeders) {
            if (feeder != main && drafts.get(feeder).tier.form().contoured()) {
                joinWhereItTouches(feeder, course);
            }
        }
    }

    /** The receiving river around a junction, upstream first. */
    private List<Integer> course(int main, int junction) {
        List<Integer> course = new ArrayList<>(List.of(main));
        for (int piece = 0; piece < PIECES_ABOVE; piece++) {
            List<Integer> above = feeders(course.get(0));
            if (above.isEmpty()) {
                break;
            }
            course.add(0, largest(above));
        }
        if (drafts.get(junction).chain.end() != ReachTracer.End.OCEAN) {
            course.add(junction);
        }
        return course;
    }

    private List<Integer> feeders(int junction) {
        List<Integer> feeders = new ArrayList<>();
        for (int index = 0; index < downstream.size(); index++) {
            if (downstream.get(index) == junction) {
                feeders.add(index);
            }
        }
        return feeders;
    }

    private int largest(List<Integer> feeders) {
        int largest = feeders.get(0);
        for (int feeder : feeders) {
            ReachDraft candidate = drafts.get(feeder);
            ReachDraft held = drafts.get(largest);
            if (candidate.catchment > held.catchment || candidate.catchment == held.catchment && candidate.id < held.id) {
                largest = feeder;
            }
        }
        return largest;
    }

    private void joinWhereItTouches(int feeder, List<Integer> course) {
        ReachDraft side = drafts.get(feeder);
        for (int point = 0; point < side.xs.length - 1; point++) {
            for (int piece = 0; piece < course.size(); piece++) {
                ReachDraft receiver = drafts.get(course.get(piece));
                Touch touch = touch(side, point, receiver);
                if (touch == null) {
                    continue;
                }
                if (hooks(side, point, touch)) {
                    joinAt(feeder, point, course, piece, landing(receiver, touch));
                }
                return;
            }
        }
    }

    private static Touch touch(ReachDraft side, int point, ReachDraft receiver) {
        int nearest = 0;
        float distance = Float.POSITIVE_INFINITY;
        for (int other = 0; other < receiver.xs.length; other++) {
            float apart = apart(side.xs[point], side.zs[point], receiver.xs[other], receiver.zs[other]);
            if (apart < distance) {
                distance = apart;
                nearest = other;
            }
        }
        float reach = side.tier.halfWidth(side.catchments[point]) + receiver.tier.halfWidth(receiver.catchments[nearest]);
        return receiver.tier.form().contoured() && distance <= reach ? new Touch(nearest, distance, reach) : null;
    }

    /** Whether the side river has much more course left after the touch than it needs to reach the middle of its receiver. */
    private static boolean hooks(ReachDraft side, int point, Touch touch) {
        float left = 0f;
        for (int next = point + 1; next < side.xs.length; next++) {
            left += apart(side.xs[next - 1], side.zs[next - 1], side.xs[next], side.zs[next]);
        }
        return left > CLEAN_JOIN_PER_REACH * touch.reach() + CLEAN_JOIN;
    }

    /**
     * The receiver point as far downstream of the touch as the side river still is from its middle, so the two meet at a slant. Points
     * inside a fold of the receiver are passed over, since the fold is cut off later.
     */
    private static int landing(ReachDraft receiver, Touch touch) {
        int last = receiver.xs.length - 1;
        int landing = touch.nearest();
        float along = 0f;
        while (landing < last && (along < touch.distance() || landing < touch.nearest() + MIN_LANDING)) {
            along += apart(receiver.xs[landing], receiver.zs[landing], receiver.xs[landing + 1], receiver.zs[landing + 1]);
            landing++;
        }
        int[] kept = ReachShaper.unfolded(receiver);
        int at = Arrays.binarySearch(kept, landing);
        return at >= 0 ? landing : kept[-at - 1];
    }

    private void joinAt(int feeder, int touch, List<Integer> course, int piece, int landing) {
        int upper = course.get(piece);
        ReachDraft receiver = drafts.get(upper);
        int end = receiver.xs.length - 1;
        if (!staysInItsWindow(drafts.get(feeder), receiver, landing)) {
            return;
        }
        if (landing >= MIN_POINTS - 1 && end - landing >= MIN_POINTS - 1) {
            drafts.set(feeder, drafts.get(feeder).endingIn(receiver, touch, landing));
            downstream.set(feeder, split(course, piece, landing));
        } else if (landing <= end / 2 && !feeders(upper).isEmpty()) {
            drafts.set(feeder, drafts.get(feeder).endingIn(receiver, touch, 0));
            downstream.set(feeder, upper);
        } else if (landing > end / 2 && downstream.get(upper) >= 0) {
            drafts.set(feeder, drafts.get(feeder).endingIn(receiver, touch, end));
            downstream.set(feeder, downstream.get(upper));
        }
    }

    /**
     * Whether every end this join moves stays in one window. A river belongs to the window its last point lies in, and neighbouring
     * windows may see different joins near their border, so a moved end must not hand a river to the other window.
     */
    private static boolean staysInItsWindow(ReachDraft side, ReachDraft receiver, int landing) {
        WindowKey window = windowOf(side, side.xs.length - 1);
        return window.equals(windowOf(receiver, 0)) && window.equals(windowOf(receiver, landing)) && window.equals(windowOf(receiver, receiver.xs.length - 1));
    }

    private static WindowKey windowOf(ReachDraft draft, int point) {
        return WindowKey.containing((int) Math.floor(draft.xs[point]), (int) Math.floor(draft.zs[point]));
    }

    private int split(List<Integer> course, int piece, int point) {
        int upper = course.get(piece);
        int lower = drafts.size();
        ReachDraft whole = drafts.get(upper);
        long id = CellHash.mix(whole.id, SALT_JOIN, Math.round(whole.xs[point]), Math.round(whole.zs[point]));
        drafts.add(whole.below(point, id));
        drafts.set(upper, whole.above(point));
        downstream.add(downstream.get(upper));
        downstream.set(upper, lower);
        course.add(piece + 1, lower);
        return lower;
    }

    private static float apart(float x, float z, float otherX, float otherZ) {
        float dx = x - otherX;
        float dz = z - otherZ;
        return (float) Math.sqrt(dx * dx + dz * dz);
    }

    private record Touch(int nearest, float distance, float reach) {
    }
}
