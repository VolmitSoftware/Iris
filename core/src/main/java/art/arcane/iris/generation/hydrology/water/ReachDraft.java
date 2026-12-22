package art.arcane.iris.generation.hydrology.water;

import java.util.Arrays;

final class ReachDraft {
    final ReachTracer.Chain chain;
    final long id;
    final HydrologyTier tier;
    final float catchment;
    final int endLevel;
    final float[] bank;
    float[] xs;
    float[] zs;
    float[] catchments;
    boolean[] ocean;
    boolean[] outletZone;
    boolean[] held;
    int[] target;
    int[] grade;
    float[] halfWidth;
    float[] depth;
    ReachStyle[] style;
    int floor;
    int carry = Integer.MAX_VALUE;
    boolean outlet;
    int downstream = -1;
    int[] incoming = new int[0];
    float maxHalfWidth;
    float fromSource;

    ReachDraft(ReachTracer.Chain chain, long id, HydrologyTier tier, float catchment, int endLevel, ReachFitter.Fitted fitted) {
        this.chain = chain;
        this.id = id;
        this.tier = tier;
        this.catchment = catchment;
        this.endLevel = endLevel;
        this.bank = fitted.bank();
        this.xs = fitted.xs();
        this.zs = fitted.zs();
        this.catchments = fitted.catchment();
        this.ocean = fitted.ocean();
        this.target = new int[xs.length];
        for (int point = 0; point < xs.length; point++) {
            target[point] = (int) Math.floor(fitted.ground()[point]) - tier.inset();
        }
    }

    private ReachDraft(ReachDraft whole, ReachTracer.Chain chain, long id, int endLevel, int from, int to) {
        this.chain = chain;
        this.id = id;
        this.tier = whole.tier;
        this.catchment = whole.catchment;
        this.endLevel = endLevel;
        this.bank = Arrays.copyOfRange(whole.bank, from, to);
        this.xs = Arrays.copyOfRange(whole.xs, from, to);
        this.zs = Arrays.copyOfRange(whole.zs, from, to);
        this.catchments = Arrays.copyOfRange(whole.catchments, from, to);
        this.ocean = Arrays.copyOfRange(whole.ocean, from, to);
        this.target = Arrays.copyOfRange(whole.target, from, to);
    }

    /** This river down to a point, where another part now carries on. */
    ReachDraft above(int point) {
        return new ReachDraft(this, new ReachTracer.Chain(chain.cells(), ReachTracer.End.CONTINUES, -1), id, Integer.MIN_VALUE, 0, point + 1);
    }

    /** The part of this river from a point on. */
    ReachDraft below(int point, long lowerId) {
        return new ReachDraft(this, chain, lowerId, endLevel, point, xs.length);
    }

    /** This river up to {@code left}, then straight into a point of the river that receives it. */
    ReachDraft endingIn(ReachDraft receiver, int left, int point) {
        double length = Math.hypot(receiver.xs[point] - xs[left], receiver.zs[point] - zs[left]);
        int steps = Math.max(1, (int) Math.round(length / ReachFitter.SPACING));
        int end = left + steps;
        ReachDraft joined = new ReachDraft(this, chain, id, endLevel, 0, end + 1);
        for (int step = 1; step <= steps; step++) {
            float share = (float) step / steps;
            joined.xs[left + step] = xs[left] + (receiver.xs[point] - xs[left]) * share;
            joined.zs[left + step] = zs[left] + (receiver.zs[point] - zs[left]) * share;
            joined.catchments[left + step] = catchments[left];
            joined.ocean[left + step] = false;
            joined.target[left + step] = Math.min(target[left], receiver.target[point]);
            joined.bank[left + step] = Math.min(bank[left], receiver.bank[point]);
        }
        joined.xs[end] = receiver.xs[point];
        joined.zs[end] = receiver.zs[point];
        return joined;
    }

    int last() {
        return grade[grade.length - 1];
    }

    boolean[] fixed() {
        boolean[] fixed = outletZone.clone();
        if (held != null) {
            for (int point = 0; point < fixed.length; point++) {
                fixed[point] |= held[point];
            }
        }
        return fixed;
    }
}
