package art.arcane.iris.world.boat;

import java.util.Arrays;

/** Predicts how an upward impulse lifts a boat, following vanilla's buoyancy and gravity. */
final class BoatAscent {
    private static final double GRAVITY = 0.04;
    private static final double FLOWING_GRAVITY = 7.0E-4;
    private static final double SUNK_BUOYANCY = 0.01;
    private static final double BUOYANCY_SCALE = GRAVITY / 0.65;
    private static final double BUOYANCY_DRAG = 0.75;
    private static final int MAX_TICKS = 200;

    private final double[] rises;

    private BoatAscent(double[] rises) {
        this.rises = rises;
    }

    static BoatAscent of(BoatState start, double speed, double y, double height, double waterSurface) {
        boolean wet = start == BoatState.IN_WATER || start.submerged();
        BoatState state = start;
        double velocity = speed;
        double current = y;
        double[] rises = new double[MAX_TICKS];
        int ticks = 0;
        while (ticks < MAX_TICKS) {
            double buoyancy = switch (state) {
                case IN_WATER -> (waterSurface - current) / height;
                case UNDER_WATER -> SUNK_BUOYANCY;
                default -> 0;
            };
            velocity -= state == BoatState.UNDER_FLOWING_WATER ? FLOWING_GRAVITY : GRAVITY;
            if (buoyancy > 0) {
                velocity = (velocity + buoyancy * BUOYANCY_SCALE) * BUOYANCY_DRAG;
            }
            if (velocity <= 0) {
                break;
            }
            current += velocity;
            rises[ticks++] = current - y;
            if (!wet || current >= waterSurface) {
                state = BoatState.IN_AIR;
            } else {
                state = current + height >= waterSurface ? BoatState.IN_WATER : start;
            }
        }
        return new BoatAscent(Arrays.copyOf(rises, ticks));
    }

    double highest() {
        return rises.length == 0 ? 0 : rises[rises.length - 1];
    }

    /** Ticks until the boat has risen this far. Only valid up to {@link #highest()}. */
    int ticksTo(double rise) {
        int ticks = 0;
        while (ticks < rises.length && rises[ticks] < rise) {
            ticks++;
        }
        return ticks + 1;
    }
}
