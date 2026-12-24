package art.arcane.iris.world.boat;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsBetterBoats;

import java.util.List;

/**
 * Follows one boat and decides when to push it. The driver's client owns the boat's movement, so a push is sent once
 * and then left alone until the boat has answered it.
 */
public final class BoatRide {
    private static final int RETRY_TICKS = 10;
    private static final int MAX_LATENCY_TICKS = 4;
    /** A tick for the boat's position to reach the server and one for the push to come back. */
    private static final int ROUND_TRIP_TICKS = 2;
    private static final int SPARE_TICKS = 3;
    /** Water on a ledge spills one block past its edge. */
    private static final double SPILL = 1;
    private static final double MAX_SWEEP = 24;
    private static final double TELEPORT = 8;
    /** Extra height, so the boat stays above the ledge for a few ticks. */
    private static final double CLEARANCE = 0.2;
    /** Longest a boat stays in the air after a push. */
    private static final int LANDING_TICKS = 40;
    private static final double REFLOAT_SPEED = 0.05;
    private static final double SINK_PER_TICK = 0.06;
    private static final double MAX_REFLOAT = 1;
    private static final double STILL = 1.0E-3;
    private static final double STALLED = 3.0E-3;
    private static final int STALLED_TICKS = 3;
    /** Client moves arrive unevenly, so one tick can hold two of them or none. */
    private static final int SPEED_SAMPLES = 4;
    private static final double CONTACT = 0.05;

    private final double[] motionX = new double[6];
    private final double[] motionZ = new double[6];
    private double lastX = Double.NaN;
    private double lastZ;
    private int ticksSincePush = RETRY_TICKS;
    private boolean leftSurface;
    private boolean jumpHeld;
    private int submergedTicks;
    private int stalledTicks;

    /** Returns the velocity to give the boat, or null to leave it alone. Call once per tick. */
    public BoatImpulse tick(BoatFrame boat, BoatTerrain terrain, IrisSettingsBetterBoats settings) {
        recordMotion(boat);
        stalledTicks = stalled(boat) ? stalledTicks + 1 : 0;
        submergedTicks = boat.state().submerged() ? submergedTicks + 1 : 0;
        boolean jumpPressed = boat.jumping() && !jumpHeld;
        jumpHeld = boat.jumping();
        ticksSincePush++;
        leftSurface |= boat.state() == BoatState.IN_AIR;
        if (ticksSincePush <= RETRY_TICKS && !(leftSurface && boat.state() != BoatState.IN_AIR)) {
            return null;
        }
        if (jumpPressed && settings.isAllowJumping()
                && (boat.state() != BoatState.IN_AIR || settings.isAllowAirJumps())) {
            return push(settings.getClimbSpeed() * settings.getJumpMultiplier());
        }
        boolean sankOnLanding = leftSurface && boat.state() == BoatState.UNDER_WATER && ticksSincePush <= LANDING_TICKS;
        double refloat = sankOnLanding ? refloat(boat, terrain) : 0;
        if (refloat > 0) {
            return push(refloat);
        }
        boolean climbs = settings.getClimbSpeed() > 0 && climbsFrom(boat, terrain, settings);
        double climb = climbs ? climb(boat, terrain, settings) : 0;
        return climb > 0 ? push(climb) : null;
    }

    public int submergedTicks() {
        return submergedTicks;
    }

    /** Whether the boat has been under water long enough to throw its riders out. */
    public boolean ejects(IrisSettingsBetterBoats settings) {
        return submergedTicks > 0 && submergedTicks >= settings.getEjectTicks();
    }

    private void recordMotion(BoatFrame boat) {
        double x = Double.isNaN(lastX) ? 0 : boat.x() - lastX;
        double z = Double.isNaN(lastX) ? 0 : boat.z() - lastZ;
        lastX = boat.x();
        lastZ = boat.z();
        boolean teleported = Math.hypot(x, z) > TELEPORT;
        for (int sample = motionX.length - 1; sample > 0; sample--) {
            motionX[sample] = teleported ? 0 : motionX[sample - 1];
            motionZ[sample] = teleported ? 0 : motionZ[sample - 1];
        }
        motionX[0] = teleported ? 0 : x;
        motionZ[0] = teleported ? 0 : z;
    }

    private double climb(BoatFrame boat, BoatTerrain terrain, IrisSettingsBetterBoats settings) {
        double velocityX = average(motionX, 0);
        double velocityZ = average(motionZ, 0);
        double speed = Math.hypot(velocityX, velocityZ);
        double climb = speed > STILL
                ? climb(boat, terrain, settings, velocityX / speed, velocityZ / speed, speed)
                : 0;
        return climb == 0 && stalledTicks >= STALLED_TICKS
                ? climb(boat, terrain, settings, steeringX(boat), steeringZ(boat), 0)
                : climb;
    }

    private boolean stalled(BoatFrame boat) {
        return boat.steering() != 0
                && motionX[0] * steeringX(boat) + motionZ[0] * steeringZ(boat) < STALLED;
    }

    private static double steeringX(BoatFrame boat) {
        return -Math.sin(Math.toRadians(boat.yaw())) * boat.steering();
    }

    private static double steeringZ(BoatFrame boat) {
        return Math.cos(Math.toRadians(boat.yaw())) * boat.steering();
    }

    /** Upward speed that lifts the boat over the ledge just before it gets there, or 0 to leave it alone. */
    private static double climb(BoatFrame boat, BoatTerrain terrain, IrisSettingsBetterBoats settings,
                                double headingX, double headingZ, double speed) {
        double water = waterSurface(boat, terrain);
        double push = settings.getClimbSpeed();
        BoatAscent ascent = BoatAscent.of(boat.state(), push, boat.y(), boat.height(), water);
        BoatAscent dryAscent = BoatAscent.of(BoatState.IN_AIR, push, boat.y(), boat.height(), water);
        double distance = speed * delay(boat) + settings.getLookAheadBlocks();
        double sweep = speed == 0 ? CONTACT : distance + SPILL + speed * dryAscent.ticksTo(dryAscent.highest());
        BoatObstacle obstacle = BoatObstacle.ahead(boat, terrain, headingX, headingZ, Math.min(sweep, MAX_SWEEP));
        if (obstacle == null || !obstacle.matches(settings.getObstacleBlocks())) {
            return 0;
        }
        double reach = boat.state() == BoatState.UNDER_WATER ? dryAscent.highest() : ascent.highest();
        double lift = obstacle.liftToClear(reach);
        if (lift > reach) {
            return 0;
        }
        boolean wetLedge = obstacle.carriesWater(lift);
        if (wetLedge) {
            // Vanilla floats a landing boat only if its top is above the block the water is in.
            double afloat = BoatObstacle.floor(boat.y() + lift + BoatObstacle.EPSILON) + 1 - boat.height() - boat.y();
            lift = afloat <= dryAscent.highest() ? Math.max(lift, afloat) : lift;
        }
        push = pushToReach(boat, boat.y(), water, push, boat.y() + lift + CLEARANCE);
        ascent = BoatAscent.of(boat.state(), push, boat.y(), boat.height(), water);
        if (speed > 0) {
            distance += speed * Math.min(ascent.ticksTo(lift) + SPARE_TICKS, ascent.ticksTo(ascent.highest()));
            distance += wetLedge ? SPILL : 0;
        }
        return obstacle.nearest() <= Math.max(CONTACT, distance) ? push : 0;
    }

    /** A boat that lands with its top a hair under the surface sinks, so lift it back to where it floats. */
    private static double refloat(BoatFrame boat, BoatTerrain terrain) {
        double water = waterSurface(boat, terrain);
        if (water - boat.height() - boat.y() > MAX_REFLOAT) {
            return 0;
        }
        double sunk = boat.y() - SINK_PER_TICK * delay(boat);
        return pushToReach(boat, sunk, water, REFLOAT_SPEED, water - boat.height() + CLEARANCE);
    }

    /** Ticks between the boat being where the server sees it and a push reaching it. */
    private static int delay(BoatFrame boat) {
        return ROUND_TRIP_TICKS + Math.min(boat.latencyTicks(), MAX_LATENCY_TICKS);
    }

    /** Water drags on the boat, so the same climb takes a harder push there. */
    private static double pushToReach(BoatFrame boat, double from, double water, double push, double target) {
        double speed = Math.max(push, REFLOAT_SPEED);
        while (from + BoatAscent.of(boat.state(), speed, from, boat.height(), water).highest() < target) {
            speed *= 1.1;
        }
        return speed;
    }

    private static boolean climbsFrom(BoatFrame boat, BoatTerrain terrain, IrisSettingsBetterBoats settings) {
        return switch (boat.state()) {
            case IN_WATER -> settings.isClimbInWater();
            case UNDER_WATER, UNDER_FLOWING_WATER -> settings.isClimbUnderwater();
            case ON_LAND -> settings.isClimbOnLand() && restsOn(boat, terrain, settings.getGroundBlocks());
            case IN_AIR -> false;
        };
    }

    private static boolean restsOn(BoatFrame boat, BoatTerrain terrain, List<String> blocks) {
        if (blocks.isEmpty()) {
            return true;
        }
        int y = BoatObstacle.floor(boat.y() - 0.01);
        for (int x = BoatObstacle.floor(boat.minX()); x <= BoatObstacle.floor(boat.maxX()); x++) {
            for (int z = BoatObstacle.floor(boat.minZ()); z <= BoatObstacle.floor(boat.maxZ()); z++) {
                if (terrain.matches(x, y, z, blocks)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Highest water surface over the hull, so a boat under a waterfall is measured against the top of the fall. */
    private static double waterSurface(BoatFrame boat, BoatTerrain terrain) {
        double surface = boat.y();
        if (boat.state() != BoatState.IN_WATER && !boat.state().submerged()) {
            return surface;
        }
        int bottom = BoatObstacle.floor(boat.y());
        for (int x = BoatObstacle.floor(boat.minX()); x <= BoatObstacle.floor(boat.maxX()); x++) {
            for (int z = BoatObstacle.floor(boat.minZ()); z <= BoatObstacle.floor(boat.maxZ()); z++) {
                surface = Math.max(surface, terrain.waterSurface(x, bottom, z));
            }
        }
        return surface;
    }

    /** Hitting the ledge already cost the boat its speed, so carry what it had just before. */
    private BoatImpulse push(double speed) {
        ticksSincePush = 0;
        leftSurface = false;
        int earlier = motionX.length - SPEED_SAMPLES;
        double recentX = average(motionX, 0);
        double recentZ = average(motionZ, 0);
        double earlierX = average(motionX, earlier);
        double earlierZ = average(motionZ, earlier);
        return Math.hypot(earlierX, earlierZ) > Math.hypot(recentX, recentZ)
                ? new BoatImpulse(earlierX, speed, earlierZ)
                : new BoatImpulse(recentX, speed, recentZ);
    }

    private static double average(double[] motion, int from) {
        double sum = 0;
        for (int sample = from; sample < from + SPEED_SAMPLES; sample++) {
            sum += motion[sample];
        }
        return sum / SPEED_SAMPLES;
    }
}
