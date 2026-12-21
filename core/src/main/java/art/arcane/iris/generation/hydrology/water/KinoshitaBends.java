package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;

/**
 * The sideways offset of a Kinoshita meander from its valley line. The heading swings by the Kinoshita curve, so bends lean
 * downstream and fatten at their apex, and a pull back toward the valley keeps the bends from drifting off it. Below a right
 * angle the curve never turns back on itself, so it is a plain offset per block along the valley, applied the same way a sine
 * meander is. Each bend draws its own length and size from the reach seed, so every planning window gets the same bends.
 */
final class KinoshitaBends {
    private static final double STEP_BLOCKS = 0.5D;
    private static final double MIN_WAVELENGTH = 24D;
    private static final double RESTORE_LIMIT = 0.5D;
    private static final double LENGTH_CENTRE = 1.05D;
    private static final double AMPLITUDE_CENTRE = 0.85D;
    private static final double AMPLITUDE_SPREAD_SHARE = 2D / 3D;
    private static final double SHORTEST_BEND_SHARE = 0.3D;
    private static final double STEEPEST_TURN = Math.toRadians(85D);
    private static final long SALT_BEND_LENGTH = 0x4b494e4c454eL;
    private static final long SALT_BEND_SIZE = 0x4b494e53495aL;
    private static final long SALT_BEND_SIDE = 0x4b494e534944L;

    private KinoshitaBends() {
    }

    static double wavelength(HydrologyTier.Meander meander, double halfWidth) {
        return Math.max(MIN_WAVELENGTH, meander.wavelength() * 2D * halfWidth);
    }

    /**
     * @param size share of the full bend angle, 1 on flat lowland
     * @return the offset at every whole block along the valley, from 0 to the length rounded up
     */
    static double[] offsets(double length, HydrologyTier.Meander meander, double halfWidth, double size, long seed) {
        int blocks = (int) Math.ceil(length);
        double[] offsets = new double[blocks + 1];
        double wavelength = wavelength(meander, halfWidth);
        Bends bends = new Bends(meander, wavelength, seed, (int) Math.ceil(2D * length / (SHORTEST_BEND_SHARE * wavelength)) + 4);
        double side = CellHash.unit(CellHash.mix(seed, SALT_BEND_SIDE, 0, 0)) < 0.5D ? -1D : 1D;
        double along = 0D;
        double lateral = 0D;
        double walked = 0D;
        int block = 1;
        while (block <= blocks) {
            double turn = side * bends.theta(walked, size) - Math.clamp(lateral / wavelength, -RESTORE_LIMIT, RESTORE_LIMIT);
            double heading = Math.clamp(turn, -STEEPEST_TURN, STEEPEST_TURN);
            double nextAlong = along + STEP_BLOCKS * Math.cos(heading);
            double nextLateral = lateral + STEP_BLOCKS * Math.sin(heading);
            while (block <= blocks && block <= nextAlong) {
                double t = (block - along) / (nextAlong - along);
                offsets[block++] = lateral + t * (nextLateral - lateral);
            }
            along = nextAlong;
            lateral = nextLateral;
            walked += STEP_BLOCKS;
        }
        return offsets;
    }

    private static final class Bends {
        private final double[] edges;
        private final double[] lengths;
        private final double[] sizes;
        private final double angle;
        private final double skew;
        private final double fatness;

        private Bends(HydrologyTier.Meander meander, double wavelength, long seed, int count) {
            edges = new double[count + 1];
            lengths = new double[count];
            sizes = new double[count];
            angle = Math.toRadians(meander.angleDegrees());
            skew = meander.skew();
            fatness = meander.fatness();
            double irregularity = meander.irregularity();
            for (int bend = 0; bend < count; bend++) {
                double lengthDraw = 2D * CellHash.unit(CellHash.mix(seed, SALT_BEND_LENGTH, bend, 0)) - 1D;
                double sizeDraw = 2D * CellHash.unit(CellHash.mix(seed, SALT_BEND_SIZE, bend, 0)) - 1D;
                lengths[bend] = 0.5D * wavelength * Math.max(SHORTEST_BEND_SHARE, LENGTH_CENTRE + irregularity * lengthDraw);
                sizes[bend] = Math.max(0D, AMPLITUDE_CENTRE + AMPLITUDE_SPREAD_SHARE * irregularity * sizeDraw);
                edges[bend + 1] = edges[bend] + lengths[bend];
            }
        }

        double theta(double walked, double size) {
            int bend = bend(walked);
            double k = Math.PI * (bend + (walked - edges[bend]) / lengths[bend]);
            double amplitude = angle * sizes[bend] * size;
            double cubed = amplitude * amplitude * amplitude;
            return amplitude * Math.sin(k) + cubed * (skew * Math.cos(3D * k) - fatness * Math.sin(3D * k));
        }

        private int bend(double walked) {
            int low = 0;
            int high = lengths.length - 1;
            while (low < high) {
                int middle = (low + high + 1) >>> 1;
                if (edges[middle] <= walked) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return low;
        }
    }
}
