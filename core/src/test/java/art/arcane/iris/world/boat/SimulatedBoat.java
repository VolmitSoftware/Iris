package art.arcane.iris.world.boat;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsBetterBoats;

import java.util.ArrayDeque;
import java.util.Deque;

/** Plays the driver's vanilla client: vanilla boat physics and collision, with impulses arriving after a delay. */
final class SimulatedBoat {
    private static final double WIDTH = 1.375;
    private static final double HEIGHT = 0.5625;
    private static final double GRAVITY = 0.04;

    private final TestTerrain terrain;
    private final BoatRide ride = new BoatRide();
    private final Deque<BoatImpulse> inFlight = new ArrayDeque<>();
    private final int latencyTicks;

    double x;
    double y;
    double z;
    double velocityX;
    double velocityY;
    double velocityZ;
    float yaw = -90;
    int steering = 1;
    boolean jumping;
    /** Two client ticks reach the server at once, then none. */
    boolean bursts;
    /** Delay the reported latency does not account for. */
    int hiddenDelay;
    int impulses;
    double highest;
    private int serverTicks;
    private double landFriction;
    private double waterLevel;
    private BoatState state;

    SimulatedBoat(TestTerrain terrain, double x, double y, double z, int latencyTicks) {
        this.terrain = terrain;
        this.x = x;
        this.y = y;
        this.z = z;
        this.highest = y;
        this.latencyTicks = latencyTicks;
        this.state = status();
    }

    void run(int ticks, IrisSettingsBetterBoats settings) {
        for (int tick = 0; tick < ticks; tick++) {
            serverTicks++;
            for (int moves = bursts ? serverTicks % 2 * 2 : 1; moves > 0; moves--) {
                simulateClient();
            }
            BoatImpulse impulse = ride.tick(new BoatFrame(x, y, z, WIDTH, HEIGHT, yaw, status(), steering, jumping,
                    latencyTicks), terrain, settings);
            inFlight.addLast(impulse == null ? new BoatImpulse(Double.NaN, 0, 0) : impulse);
            if (impulse != null) {
                impulses++;
            }
            if (inFlight.size() > latencyTicks + hiddenDelay) {
                BoatImpulse arrived = inFlight.removeFirst();
                if (!Double.isNaN(arrived.x())) {
                    velocityX = arrived.x();
                    velocityY = arrived.y();
                    velocityZ = arrived.z();
                }
            }
        }
    }

    BoatRide ride() {
        return ride;
    }

    private void simulateClient() {
        BoatState previous = state;
        state = status();
        double friction = 0.05;
        double gravity = -GRAVITY;
        double buoyancy = 0;
        if (previous == BoatState.IN_AIR && state != BoatState.IN_AIR && state != BoatState.ON_LAND) {
            double surface = waterLevelAbove() - HEIGHT + 0.101;
            if (slide(1, surface - y) == surface - y) {
                y = surface;
                velocityY = 0;
            }
            state = BoatState.IN_WATER;
        } else {
            switch (state) {
                case IN_WATER -> {
                    buoyancy = (waterLevel - y) / HEIGHT;
                    friction = 0.9;
                }
                case UNDER_FLOWING_WATER -> {
                    gravity = -7.0E-4;
                    friction = 0.9;
                }
                case UNDER_WATER -> {
                    buoyancy = 0.01;
                    friction = 0.45;
                }
                case IN_AIR -> friction = 0.9;
                case ON_LAND -> {
                    friction = landFriction;
                    landFriction /= 2;
                }
            }
            velocityX *= friction;
            velocityZ *= friction;
            velocityY += gravity;
            if (buoyancy > 0) {
                velocityY = (velocityY + buoyancy * (GRAVITY / 0.65)) * 0.75;
            }
        }
        double radians = Math.toRadians(yaw);
        double thrust = steering > 0 ? 0.04 : steering < 0 ? -0.005 : 0;
        velocityX -= Math.sin(radians) * thrust;
        velocityZ += Math.cos(radians) * thrust;
        move();
        highest = Math.max(highest, y);
    }

    private void move() {
        double movedY = slide(1, velocityY);
        y += movedY;
        if (movedY != velocityY) {
            velocityY = 0;
        }
        double movedX = slide(0, velocityX);
        x += movedX;
        if (movedX != velocityX) {
            velocityX = 0;
        }
        double movedZ = slide(2, velocityZ);
        z += movedZ;
        if (movedZ != velocityZ) {
            velocityZ = 0;
        }
    }

    private double slide(int axis, double distance) {
        double[] minimum = {x - WIDTH / 2, y, z - WIDTH / 2};
        double[] maximum = {x + WIDTH / 2, y + HEIGHT, z + WIDTH / 2};
        double allowed = distance;
        int reach = (int) Math.ceil(Math.abs(distance)) + 1;
        for (int blockX = floor(minimum[0]) - reach; blockX <= floor(maximum[0]) + reach; blockX++) {
            for (int blockY = floor(minimum[1]) - reach; blockY <= floor(maximum[1]) + reach; blockY++) {
                for (int blockZ = floor(minimum[2]) - reach; blockZ <= floor(maximum[2]) + reach; blockZ++) {
                    for (BoatTerrain.Box box : terrain.collision(blockX, blockY, blockZ)) {
                        double[] low = {box.minX(), box.minY(), box.minZ()};
                        double[] high = {box.maxX(), box.maxY(), box.maxZ()};
                        boolean aligned = true;
                        for (int other = 0; other < 3; other++) {
                            aligned &= other == axis
                                    || (high[other] > minimum[other] + 1.0E-7 && low[other] < maximum[other] - 1.0E-7);
                        }
                        if (!aligned) {
                            continue;
                        }
                        if (distance > 0 && low[axis] >= maximum[axis] - 1.0E-7) {
                            allowed = Math.min(allowed, low[axis] - maximum[axis]);
                        } else if (distance < 0 && high[axis] <= minimum[axis] + 1.0E-7) {
                            allowed = Math.max(allowed, high[axis] - minimum[axis]);
                        }
                    }
                }
            }
        }
        return Math.abs(allowed) < 1.0E-7 ? 0 : allowed;
    }

    private double waterLevelAbove() {
        for (int blockY = floor(y + HEIGHT); blockY < Math.ceil(y + HEIGHT - velocityY); blockY++) {
            double height = 0;
            for (int blockX = floor(x - WIDTH / 2); blockX < Math.ceil(x + WIDTH / 2); blockX++) {
                for (int blockZ = floor(z - WIDTH / 2); blockZ < Math.ceil(z + WIDTH / 2); blockZ++) {
                    height = Math.max(height, terrain.waterHeight(blockX, blockY, blockZ));
                }
            }
            if (height < 1) {
                return blockY + height;
            }
        }
        return Math.ceil(y + HEIGHT - velocityY) + 1;
    }

    BoatState status() {
        double top = y + HEIGHT;
        BoatState submerged = null;
        waterLevel = -Double.MAX_VALUE;
        double friction = 0;
        int contacts = 0;
        for (int blockX = floor(x - WIDTH / 2); blockX < Math.ceil(x + WIDTH / 2); blockX++) {
            for (int blockZ = floor(z - WIDTH / 2); blockZ < Math.ceil(z + WIDTH / 2); blockZ++) {
                int topBlock = floor(top);
                double topWater = terrain.waterHeight(blockX, topBlock, blockZ);
                if (topWater > 0 && top + 0.001 < topBlock + topWater) {
                    if (terrain.flowing(blockX, topBlock, blockZ)) {
                        submerged = BoatState.UNDER_FLOWING_WATER;
                    } else if (submerged == null) {
                        submerged = BoatState.UNDER_WATER;
                    }
                }
                int bottomBlock = floor(y);
                double bottomWater = terrain.waterHeight(blockX, bottomBlock, blockZ);
                if (bottomWater > 0) {
                    waterLevel = Math.max(waterLevel, bottomBlock + bottomWater);
                }
                for (BoatTerrain.Box box : terrain.collision(blockX, floor(y - 0.001), blockZ)) {
                    if (box.maxY() > y - 0.001 && box.maxX() > x - WIDTH / 2 + 1.0E-7 && box.minX() < x + WIDTH / 2 - 1.0E-7
                            && box.maxZ() > z - WIDTH / 2 + 1.0E-7 && box.minZ() < z + WIDTH / 2 - 1.0E-7) {
                        friction += terrain.block(blockX, floor(y - 0.001), blockZ).contains("ice") ? 0.98 : 0.6;
                        contacts++;
                    }
                }
            }
        }
        if (submerged != null) {
            waterLevel = top;
            return submerged;
        }
        if (waterLevel > y) {
            return BoatState.IN_WATER;
        }
        if (contacts > 0) {
            landFriction = friction / contacts;
            return BoatState.ON_LAND;
        }
        return BoatState.IN_AIR;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
