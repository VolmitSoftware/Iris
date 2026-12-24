package art.arcane.iris.world.boat;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsBetterBoats;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BoatRideTest {
    private static final double FLOATING = 0.523;

    @Test
    public void climbsAnIceStaircaseAtEveryLatency() {
        for (int latency = 0; latency <= 6; latency++) {
            SimulatedBoat boat = new SimulatedBoat(iceStaircase(), 2, 1, 0.5, latency);
            boat.run(400, enabled());
            assertTrue("latency " + latency + " stopped at y=" + boat.y, boat.y >= 4);
        }
    }

    @Test
    public void climbsAStreamThatStepsUpOneBlockAtATime() {
        for (int latency = 0; latency <= 6; latency++) {
            SimulatedBoat boat = new SimulatedBoat(steppedStream(), 3, FLOATING, 0.5, latency);
            boat.run(600, enabled());
            assertTrue("latency " + latency + " stopped at y=" + boat.y, boat.y >= 3);
        }
    }

    @Test
    public void vanillaBoatCannotClimbTheSameStream() {
        SimulatedBoat boat = new SimulatedBoat(steppedStream(), 3, FLOATING, 0.5, 0);
        IrisSettingsBetterBoats blocked = enabled();
        blocked.obstacleBlocks = List.of("minecraft:bedrock");

        boat.run(600, blocked);

        assertTrue(boat.y < 1.5);
        assertEquals(0, boat.impulses);
    }

    @Test
    public void ridesAWaterfallToItsTop() {
        TestTerrain terrain = new TestTerrain()
                .solid(0, -1, -3, 40, -1, 3, "minecraft:stone")
                .water(0, 0, -3, 9, 0, 3, true)
                .solid(10, 0, -3, 40, 4, 3, "minecraft:stone")
                .water(9, 1, -3, 9, 5, 3, false)
                .water(10, 5, -3, 40, 5, 3, true)
                .solid(41, 0, -3, 41, 20, 3, "minecraft:stone");
        SimulatedBoat boat = new SimulatedBoat(terrain, 3, FLOATING, 0.5, 2);

        boat.run(400, enabled());

        assertTrue("stopped at y=" + boat.y, boat.y >= 5);
    }

    @Test
    public void aSunkenBoatClimbsAlongTheBottom() {
        TestTerrain terrain = new TestTerrain()
                .solid(0, -1, -3, 40, -1, 3, "minecraft:stone")
                .solid(8, 0, -3, 40, 0, 3, "minecraft:stone")
                .water(0, 0, -3, 40, 5, 3, true);
        SimulatedBoat boat = new SimulatedBoat(terrain, 5, 0, 0.5, 2);
        boat.run(200, enabled());
        assertTrue("stopped at x=" + boat.x, boat.x > 9);

        SimulatedBoat stuck = new SimulatedBoat(terrain, 5, 0, 0.5, 2);
        IrisSettingsBetterBoats surfaceOnly = enabled();
        surfaceOnly.climbUnderwater = false;
        stuck.run(200, surfaceOnly);
        assertTrue(stuck.x < 8);
    }

    @Test
    public void leavesWallsThatAreTooTallAlone() {
        TestTerrain terrain = flatIce().solid(10, 1, -3, 12, 3, 3, "minecraft:stone");
        SimulatedBoat boat = new SimulatedBoat(terrain, 2, 1, 0.5, 1);

        boat.run(200, enabled());

        assertEquals(0, boat.impulses);
        assertEquals(1, boat.highest, 1.0E-6);
    }

    @Test
    public void fencesStillStopABoat() {
        TestTerrain terrain = flatIce();
        for (int z = -3; z <= 3; z++) {
            terrain.slab(10, 1, z, 1.5);
        }
        SimulatedBoat boat = new SimulatedBoat(terrain, 2, 1, 0.5, 1);

        boat.run(200, enabled());

        assertEquals(0, boat.impulses);
        assertTrue(boat.x < 10);
    }

    @Test
    public void doesNotHopUnderAGapTheHullCannotFit() {
        TestTerrain terrain = flatIce()
                .solid(10, 1, -3, 12, 1, 3, "minecraft:stone")
                .solid(10, 3, -3, 12, 3, 3, "minecraft:stone");
        for (int z = -3; z <= 3; z++) {
            terrain.slab(10, 2, z, 0.5);
        }
        SimulatedBoat boat = new SimulatedBoat(terrain, 2, 1, 0.5, 1);

        boat.run(200, enabled());

        assertEquals(0, boat.impulses);
    }

    @Test
    public void oneImpulseClearsOneLedge() {
        TestTerrain terrain = flatIce().solid(10, 1, -3, 100, 1, 3, "minecraft:packed_ice");
        SimulatedBoat boat = new SimulatedBoat(terrain, 2, 1, 0.5, 3);

        boat.run(100, enabled());

        assertEquals(2, boat.y, 1.0E-6);
        assertEquals(1, boat.impulses);
        assertTrue(boat.highest < 2.5);
    }

    @Test
    public void startsClimbingFromAStandstillAgainstTheLedge() {
        TestTerrain terrain = flatIce().solid(10, 1, -3, 100, 1, 3, "minecraft:packed_ice");
        SimulatedBoat boat = new SimulatedBoat(terrain, 10 - 1.375 / 2, 1, 0.5, 1);

        boat.run(60, enabled());

        assertEquals(2, boat.y, 1.0E-6);
    }

    @Test
    public void aParkedBoatNeverHops() {
        TestTerrain terrain = flatIce().solid(10, 1, -3, 100, 1, 3, "minecraft:packed_ice");
        SimulatedBoat boat = new SimulatedBoat(terrain, 10 - 1.375 / 2, 1, 0.5, 1);
        boat.steering = 0;

        boat.run(200, enabled());

        assertEquals(0, boat.impulses);
    }

    @Test
    public void glidingAlongASideWallDoesNotHopOntoIt() {
        TestTerrain terrain = flatIce().solid(0, 1, 2, 100, 1, 3, "minecraft:stone");
        SimulatedBoat boat = new SimulatedBoat(terrain, 2, 1, 2 - 1.375 / 2, 1);
        boat.yaw = -80;

        boat.run(60, enabled());

        assertEquals(0, boat.impulses);
        assertTrue(boat.x > 5);
    }

    @Test
    public void keepsItsSpeedOverALedge() {
        for (int latency = 0; latency <= 4; latency++) {
            TestTerrain ice = flatIce().solid(30, 1, -3, 100, 1, 3, "minecraft:packed_ice");
            assertSpeedKept("ice, latency " + latency, new SimulatedBoat(ice, 2, 1, 0.5, latency), 30);
            assertSpeedKept("stream, latency " + latency, new SimulatedBoat(steppedStream(), 3, FLOATING, 0.5, latency), 8);
        }
    }

    @Test
    public void surfaceTogglesAndBlockListsLimitClimbing() {
        TestTerrain ice = flatIce().solid(10, 1, -3, 100, 1, 3, "minecraft:packed_ice");

        IrisSettingsBetterBoats noLand = enabled();
        noLand.climbOnLand = false;
        assertEquals(0, climbs(ice, 1, noLand));

        IrisSettingsBetterBoats wrongGround = enabled();
        wrongGround.groundBlocks = List.of("minecraft:sand");
        assertEquals(0, climbs(ice, 1, wrongGround));

        IrisSettingsBetterBoats rightGround = enabled();
        rightGround.groundBlocks = List.of("minecraft:packed_ice");
        assertEquals(1, climbs(ice, 1, rightGround));

        IrisSettingsBetterBoats wrongObstacle = enabled();
        wrongObstacle.obstacleBlocks = List.of("minecraft:sand");
        assertEquals(0, climbs(ice, 1, wrongObstacle));

        IrisSettingsBetterBoats noWater = enabled();
        noWater.climbInWater = false;
        noWater.climbUnderwater = false;
        assertEquals(0, climbs(steppedStream(), FLOATING, noWater));
    }

    @Test
    public void jumpingNeedsTheOptionAndOnePressPerJump() {
        SimulatedBoat off = new SimulatedBoat(flatIce(), 2, 1, 0.5, 0);
        off.jumping = true;
        off.run(40, enabled());
        assertEquals(0, off.impulses);

        IrisSettingsBetterBoats settings = enabled();
        settings.allowJumping = true;
        SimulatedBoat held = new SimulatedBoat(flatIce(), 2, 1, 0.5, 0);
        held.jumping = true;
        held.run(60, settings);
        assertEquals(1, held.impulses);
        assertTrue(held.highest > 2);

        held.jumping = false;
        held.run(1, settings);
        held.jumping = true;
        held.run(1, settings);
        assertEquals(2, held.impulses);
    }

    @Test
    public void airJumpsNeedTheirOwnOption() {
        IrisSettingsBetterBoats settings = enabled();
        settings.allowJumping = true;
        BoatTerrain empty = new TestTerrain();
        assertNull(new BoatRide().tick(airborne(true), empty, settings));

        settings.allowAirJumps = true;
        BoatImpulse impulse = new BoatRide().tick(airborne(true), empty, settings);
        assertEquals(0.42, impulse.y(), 1.0E-9);
    }

    @Test
    public void holdsRidersUnderWaterUntilTheConfiguredTick() {
        IrisSettingsBetterBoats settings = enabled();
        settings.ejectTicks = 3;
        BoatRide ride = new BoatRide();
        BoatTerrain empty = new TestTerrain();
        BoatFrame sunk = new BoatFrame(0, 0, 0, 1.375, 0.5625, 0, BoatState.UNDER_WATER, 0, false, 0);

        ride.tick(sunk, empty, settings);
        ride.tick(sunk, empty, settings);
        assertEquals(2, ride.submergedTicks());
        assertFalse(ride.ejects(settings));
        ride.tick(sunk, empty, settings);
        assertTrue(ride.ejects(settings));

        ride.tick(airborne(false), empty, settings);
        assertEquals(0, ride.submergedTicks());
    }

    @Test
    public void staysAfloatUpAStreamDespiteLateClients() {
        for (int latency = 0; latency <= 4; latency += 2) {
            for (int delay = 0; delay <= 4; delay++) {
                for (int start = 0; start < 6; start++) {
                    SimulatedBoat boat = new SimulatedBoat(steppedStream(), 1 + start * 0.15, FLOATING, 0.5, latency);
                    boat.hiddenDelay = delay;
                    int ticks = 0;
                    while (boat.x < 30 && ticks++ < 300) {
                        boat.run(1, enabled());
                    }
                    assertEquals("start " + start + ", latency " + latency + ", delay " + delay + ", x " + boat.x,
                            BoatState.IN_WATER, boat.status());
                }
            }
        }
    }

    @Test(timeout = 10_000)
    public void zeroClimbSpeedNeverPushes() {
        TestTerrain terrain = new TestTerrain()
                .solid(0, -1, -3, 40, -1, 3, "minecraft:stone")
                .water(0, 0, -3, 9, 0, 3, true);
        for (int z = -3; z <= 3; z++) {
            terrain.slab(10, 0, z, 0.4);
        }
        IrisSettingsBetterBoats settings = enabled();
        settings.climbSpeed = 0;
        for (double y = 0.2; y < 0.6; y += 0.01) {
            SimulatedBoat boat = new SimulatedBoat(terrain, 9, y, 0.5, 0);
            boat.run(20, settings);
            assertEquals("from y=" + y, 0, boat.impulses);
        }
    }

    @Test
    public void onlyRefloatsABoatJustUnderTheSurface() {
        assertTrue(pushAfterLandingIn(1).y() > 0);
        assertNull(pushAfterLandingIn(10));
    }

    @Test
    public void unevenPacketsDoNotThrowOffTheTiming() {
        for (int roundTrip = 2; roundTrip <= 3; roundTrip++) {
            for (int latency = 0; latency <= 4; latency++) {
                for (int start = 0; start < 8; start++) {
                    TestTerrain ice = flatIce().solid(30, 1, -3, 100, 1, 3, "minecraft:packed_ice");
                    SimulatedBoat boat = new SimulatedBoat(ice, 2 + start * 0.25, 1, 0.5, latency);
                    boat.bursts = true;
                    boat.hiddenDelay = roundTrip;
                    assertSpeedKept("start " + start + ", latency " + latency + "+" + roundTrip, boat, 30);
                }
            }
        }
    }

    private static void assertSpeedKept(String name, SimulatedBoat boat, double ledge) {
        double approach = 0;
        double slowest = Double.POSITIVE_INFINITY;
        for (int tick = 0; tick < 200 && boat.x < ledge + 2; tick++) {
            boat.run(1, enabled());
            if (boat.impulses == 0) {
                approach = boat.velocityX;
            } else {
                slowest = Math.min(slowest, boat.velocityX);
            }
        }
        assertTrue(name + " never crossed", boat.x >= ledge + 2);
        // Vanilla takes a tenth of a boat's speed for every tick in the air.
        assertTrue(name + " slowed from " + approach + " to " + slowest, slowest > approach * 0.45);
    }

    private static int climbs(TestTerrain terrain, double y, IrisSettingsBetterBoats settings) {
        SimulatedBoat boat = new SimulatedBoat(terrain, 3, y, 0.5, 0);
        boat.run(80, settings);
        return Math.min(1, boat.impulses);
    }

    private static BoatImpulse pushAfterLandingIn(int waterDepth) {
        IrisSettingsBetterBoats settings = enabled();
        settings.allowJumping = true;
        TestTerrain terrain = new TestTerrain().water(-3, 0, -3, 3, waterDepth - 1, 3, true);
        BoatRide ride = new BoatRide();
        ride.tick(new BoatFrame(0, 0.3, 0, 1.375, 0.5625, 0, BoatState.ON_LAND, 0, true, 0), terrain, settings);
        ride.tick(new BoatFrame(0, 0.3, 0, 1.375, 0.5625, 0, BoatState.IN_AIR, 0, false, 0), terrain, settings);
        return ride.tick(new BoatFrame(0, 0.3, 0, 1.375, 0.5625, 0, BoatState.UNDER_WATER, 0, false, 0),
                terrain, settings);
    }

    private static BoatFrame airborne(boolean jumping) {
        return new BoatFrame(0, 50, 0, 1.375, 0.5625, 0, BoatState.IN_AIR, 0, jumping, 0);
    }

    private static TestTerrain flatIce() {
        return new TestTerrain()
                .solid(0, 0, -3, 100, 0, 3, "minecraft:packed_ice")
                .solid(101, 0, -3, 101, 20, 3, "minecraft:stone");
    }

    private static TestTerrain iceStaircase() {
        TestTerrain terrain = flatIce();
        for (int step = 1; step <= 3; step++) {
            terrain.solid(step * 8, step, -3, 100, step, 3, "minecraft:packed_ice");
        }
        return terrain;
    }

    private static TestTerrain steppedStream() {
        TestTerrain terrain = new TestTerrain().solid(0, -1, -3, 400, -1, 3, "minecraft:stone");
        for (int step = 0; step <= 3; step++) {
            int start = step * 8;
            if (step > 0) {
                terrain.solid(start, step - 1, -3, 400, step - 1, 3, "minecraft:stone");
                terrain.water(start - 1, step, -3, start - 1, step, 3, false);
            }
            terrain.water(start, step, -3, step == 3 ? 400 : start + 7, step, 3, true);
        }
        return terrain;
    }

    private static IrisSettingsBetterBoats enabled() {
        IrisSettingsBetterBoats settings = new IrisSettingsBetterBoats();
        settings.enabled = true;
        return settings;
    }
}
