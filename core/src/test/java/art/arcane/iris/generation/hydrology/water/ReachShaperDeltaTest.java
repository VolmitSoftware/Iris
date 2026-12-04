package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.testsupport.DeltaCoast;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.FINE;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.coveringPoint;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.disk;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.ends;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.maximum;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.minimum;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.trailingMouth;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.turn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperDeltaTest {
    @Test
    public void majorMouthSplitsIntoSeededDistributaries() {
        for (int channels = 2; channels <= 4; channels++) {
            HydrologySettings settings = DeltaCoast.settings(channels);
            ShapedNetwork shaped = cleanDelta(settings, SEED);
            Reach parent = DeltaCoast.river(shaped, DeltaCoast.ROW);
            List<Reach> fan = distributaries(shaped, parent);
            assertEquals(channels + " delta channels", channels, fan.size());
            assertEquals("only the river and its delta", channels + 1, shaped.reaches().size());
            int estuary = trailingMouth(parent);
            float halfWidth = parent.halfWidth()[estuary] / (float) Math.sqrt(channels);
            for (Reach channel : fan) {
                int last = channel.xs().length - 1;
                assertEquals(channel.toString(), 0L, channel.downstreamId());
                assertEquals(channel.toString(), parent.tier(), channel.tier());
                for (int point = 0; point <= last; point++) {
                    assertEquals(channel + " at sea level at " + point, SEA_LEVEL, channel.grade()[point]);
                    assertEquals(channel + " is a mouth at " + point, ReachStyle.MOUTH, channel.style()[point]);
                    assertEquals(channel + " half-width at " + point, halfWidth, channel.halfWidth()[point], 1e-6f);
                }
                assertTrue(channel + " branches below the estuary start", channel.xs()[0] > parent.xs()[estuary]);
                assertTrue(channel + " ends where the sea begins",
                        DeltaCoast.ground(fineNode(channel.xs()[last]), fineNode(channel.zs()[last])) <= SEA_LEVEL);
                assertTrue(channel + " crosses land first", DeltaCoast.ground(fineNode(channel.xs()[1]), fineNode(channel.zs()[1])) > SEA_LEVEL);
                double angle = Math.toDegrees(Math.atan2(Math.abs(channel.zs()[last] - channel.zs()[0]), channel.xs()[last] - channel.xs()[0]));
                assertTrue(channel + " fans out within the spread: " + angle, angle > 3D && angle < 37D);
                assertEquals(channel + " depth meets the seabed", HydrologyTier.MINIMUM_DEPTH, channel.depth()[last], 1e-6f);
            }
            assertDeltaClear(shaped, List.of());
            assertEquals("deterministic", byId(shaped.reaches()), byId(cleanDelta(settings, SEED).reaches()));
            assertEquals("independent of the grid origin", byId(shaped.reaches()),
                    byId(DeltaCoast.shape(settings, -64, -40, List.of(), DeltaCoast.NO_NEIGHBOUR, SEED).reaches()));
            List<Reach> reseeded = DeltaCoast.deltaChannels(cleanDelta(settings, SEED + 1L));
            assertEquals(channels, reseeded.size());
            assertNotEquals("the seed chooses the channels", ends(fan), ends(reseeded));
        }
    }

    @Test
    public void deltaChannelAcrossAPondIsLeftOut() {
        HydrologySettings settings = DeltaCoast.settings(2);
        CleanFan fan = cleanFan(settings);
        int far = fan.north().xs().length - 3;
        int pondX = Math.round(fan.north().xs()[far]);
        int pondZ = Math.round(fan.north().zs()[far]);
        Pond pond = new Pond(91L, PondKind.NATURAL, SEA_LEVEL + 1, SEA_LEVEL - 1, 0, 0, SEA_LEVEL + 1.5f, disk(pondX, pondZ, 2), 0L, 0, "water",
                pondX, pondZ);
        assertTrue("the pond lies on the northern channel", coversMask(fan.north(), pond.mask()));
        ShapedNetwork ponded = DeltaCoast.shape(settings, 0, 0, List.of(pond), DeltaCoast.NO_NEIGHBOUR, SEED);
        assertFalse("the pond lies clear of the river", coversMask(DeltaCoast.river(ponded, DeltaCoast.ROW), pond.mask()));
        assertEquals("a channel that would cross a pond is left out", List.of(fan.south()), DeltaCoast.deltaChannels(ponded));
        assertDeltaClear(ponded, List.of(pond));
    }

    @Test
    public void deltaChannelOverHighGroundIsLeftOut() {
        HydrologySettings settings = DeltaCoast.settings(2);
        CleanFan fan = cleanFan(settings);
        boolean climbs = false;
        for (int point = 0; point < fan.north().xs().length; point++) {
            climbs |= fan.north().zs()[point] > DeltaCoast.HILL_Z + 2 && fan.north().xs()[point] < DeltaCoast.COAST_X - 4D;
        }
        assertTrue("the northern channel would climb the hill", climbs);
        ShapedNetwork hill = DeltaCoast.shape(settings, 0, 0, List.of(), DeltaCoast.NO_NEIGHBOUR, SEED, DeltaCoast::northHill);
        assertEquals("a channel that would cut through ground above the fill limit is left out", List.of(fan.south()),
                DeltaCoast.deltaChannels(hill));
        assertDeltaClear(hill, List.of());
    }

    @Test
    public void deltaChannelsTowardAnotherRiverAreLeftOut() {
        HydrologySettings settings = DeltaCoast.settings(2);
        CleanFan fan = cleanFan(settings);
        int neighbourRow = DeltaCoast.ROW + 32;
        ShapedNetwork twin = DeltaCoast.shape(settings, 0, 0, List.of(), neighbourRow, SEED);
        Reach neighbour = DeltaCoast.river(twin, neighbourRow);
        assertTrue("the northern channel would cross the neighbouring river", crossesWater(fan.north(), neighbour));
        assertEquals("a channel that would cross another river is left out", List.of(fan.south()),
                distributaries(twin, DeltaCoast.river(twin, DeltaCoast.ROW)));
        List<Reach> outward = distributaries(twin, neighbour);
        assertEquals("the other river keeps its outward channel", 1, outward.size());
        assertTrue(outward.get(0) + " turns away from the first river", outward.get(0).zs()[outward.get(0).xs().length - 1] > neighbourRow);
        assertDeltaClear(twin, List.of());
    }

    private static ShapedNetwork cleanDelta(HydrologySettings settings, long seed) {
        return DeltaCoast.shape(settings, 0, 0, List.of(), DeltaCoast.NO_NEIGHBOUR, seed);
    }

    private static CleanFan cleanFan(HydrologySettings settings) {
        List<Reach> clean = DeltaCoast.deltaChannels(cleanDelta(settings, SEED));
        assertEquals("two delta channels on the clean coast", 2, clean.size());
        Reach first = clean.get(0);
        boolean firstNorth = first.zs()[first.xs().length - 1] > DeltaCoast.ROW;
        return firstNorth ? new CleanFan(first, clean.get(1)) : new CleanFan(clean.get(1), first);
    }

    private static List<Reach> distributaries(ShapedNetwork shaped, Reach parent) {
        List<Reach> fan = new ArrayList<>();
        for (Reach reach : DeltaCoast.deltaChannels(shaped)) {
            if (branchesFrom(reach, parent)) {
                fan.add(reach);
            }
        }
        return fan;
    }

    private static boolean branchesFrom(Reach channel, Reach parent) {
        int point = coveringPoint(parent, Math.round(channel.xs()[0]), Math.round(channel.zs()[0]));
        return point >= 0 && parent.grade()[point] == SEA_LEVEL;
    }

    private static void assertDeltaClear(ShapedNetwork shaped, List<Pond> ponds) {
        List<Reach> fan = DeltaCoast.deltaChannels(shaped);
        for (Reach channel : fan) {
            Reach parent = null;
            for (Reach reach : shaped.reaches()) {
                if (reach.style()[0] != ReachStyle.MOUTH && branchesFrom(channel, reach)) {
                    parent = reach;
                }
            }
            assertNotNull(channel + " branches from a river's estuary", parent);
            for (Reach other : shaped.reaches()) {
                boolean sibling = other != channel && fan.contains(other) && branchesFrom(other, parent)
                        && other.xs()[0] == channel.xs()[0] && other.zs()[0] == channel.zs()[0];
                if (other == channel || other == parent || sibling) {
                    continue;
                }
                assertFalse(channel + " crosses " + other, crossesWater(channel, other));
            }
            for (Reach sibling : fan) {
                if (sibling != channel && sibling.xs()[0] == channel.xs()[0] && sibling.zs()[0] == channel.zs()[0]) {
                    assertFalse(channel + " and " + sibling + " cross", linesCross(channel, sibling));
                }
            }
            for (Pond pond : ponds) {
                assertFalse(channel + " crosses pond " + pond.id(), coversMask(channel, pond.mask()));
            }
            for (int z = (int) Math.floor(minimum(channel.zs())) - 16; z <= (int) Math.ceil(maximum(channel.zs())) + 16; z++) {
                for (int x = (int) Math.floor(minimum(channel.xs())) - 16; x <= (int) Math.ceil(maximum(channel.xs())) + 16; x++) {
                    int point = coveringPoint(parent, x, z);
                    assertTrue(channel + " meets its river above the sea at " + x + "," + z,
                            coveringPoint(channel, x, z) < 0 || point < 0 || parent.grade()[point] == SEA_LEVEL);
                }
            }
        }
    }

    private static boolean crossesWater(Reach channel, Reach other) {
        for (int z = (int) Math.floor(minimum(channel.zs())) - 16; z <= (int) Math.ceil(maximum(channel.zs())) + 16; z++) {
            for (int x = (int) Math.floor(minimum(channel.xs())) - 16; x <= (int) Math.ceil(maximum(channel.xs())) + 16; x++) {
                if (coveringPoint(channel, x, z) >= 0 && coveringPoint(other, x, z) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean coversMask(Reach reach, PondMask mask) {
        for (int j = 0; j < mask.depth(); j++) {
            for (int i = 0; i < mask.width(); i++) {
                if (mask.node(i, j) && coveringPoint(reach, mask.originX() + i * mask.step(), mask.originZ() + j * mask.step()) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean linesCross(Reach first, Reach second) {
        for (int a = 1; a + 1 < first.xs().length; a++) {
            for (int b = 1; b + 1 < second.xs().length; b++) {
                if (segmentsCross(first.xs()[a], first.zs()[a], first.xs()[a + 1], first.zs()[a + 1], second.xs()[b], second.zs()[b],
                        second.xs()[b + 1], second.zs()[b + 1])) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean segmentsCross(double ax, double az, double bx, double bz, double cx, double cz, double dx, double dz) {
        double first = turn(ax, az, bx, bz, cx, cz);
        double second = turn(ax, az, bx, bz, dx, dz);
        double third = turn(cx, cz, dx, dz, ax, az);
        double fourth = turn(cx, cz, dx, dz, bx, bz);
        return first * second < 0D && third * fourth < 0D;
    }

    private static double fineNode(float coordinate) {
        return Math.floor(coordinate / FINE + 0.5D) * FINE;
    }

    private record CleanFan(Reach north, Reach south) {
    }
}
