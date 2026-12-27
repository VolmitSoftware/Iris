package art.arcane.iris.generation.decoration;

/**
 * How thickly plants stand over ground that is ordered by the noise of their style, from rank 0 in the middle of the
 * patches to rank 1 furthest away: {@code middle} at first, falling evenly to {@code edge} at {@code reach}, and
 * {@code edge} from there on.
 */
public record PatchShape(double middle, double edge, double reach) {
    /** The part of the plants that stands anywhere, in a patch or not. */
    private static final double LONERS = 0.2;

    /**
     * @param share     the plants on all ground
     * @param patchFill how much thicker the plants stand in the middle of a patch than between the patches
     */
    public static PatchShape of(double share, double patchFill) {
        double loners = share * LONERS;
        double fill = Math.min(patchFill, 1D - loners);
        double reach = 2D * (share - loners) / fill;
        if (reach < 1D) {
            return new PatchShape(loners + fill, loners, reach);
        }
        double half = Math.min(fill / 2D, 1D - share);
        return new PatchShape(share + half, share - half, 1D);
    }

    public double at(double rank) {
        return rank >= reach ? edge : middle + (edge - middle) * rank / reach;
    }

    /** The mean share of the ground between two ranks. */
    public double between(double from, double to) {
        return to > from ? (upTo(to) - upTo(from)) / (to - from) : at(from);
    }

    private double upTo(double rank) {
        double inside = Math.min(rank, reach);
        double falling = reach > 0D ? (middle - edge) * inside * (1D - inside / (2D * reach)) : 0D;
        return edge * rank + falling;
    }
}
