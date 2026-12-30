package art.arcane.iris.generation.procedural.part;

/**
 * Three reversible integer shears. The sample for each row is independent of the coordinate being moved.
 * Later shears read the earlier ones' result, so even a strong warp never maps two blocks to one.
 * Studio exports this class for the sketch.
 */
public final class WarpStep {
    public static final int PASSES = 3;
    private int x;
    private int y;
    private int z;

    public WarpStep(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public int x() { return x; }
    public int y() { return y; }
    public int z() { return z; }

    public int u(int pass) {
        return pass == 0 ? x : pass == 1 ? z : -x;
    }

    public int v(int pass) {
        return pass == 0 ? z : y;
    }

    public double strength(int pass, double east, double up, double south, double fade, boolean rooted) {
        if (pass == 0) return rooted ? 0.0 : up;
        double amount = pass == 1 ? east : south;
        return fade <= 0.0 ? amount : amount * Math.min(1.0, Math.max(0.0, y / fade));
    }

    public void shift(int pass, double amount, double sample) {
        int blocks = (int) Math.rint(amount * (Math.min(1.0, Math.max(0.0, sample)) * 2.0 - 1.0));
        if (pass == 0) {
            y += blocks;
        } else if (pass == 1) {
            x += blocks;
        } else {
            z += blocks;
        }
    }
}
