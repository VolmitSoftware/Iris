package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.testsupport.TierForms;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ReachSegmentsTest {
    private static final HydrologyTier TIER = new HydrologyTier("test", 0f, 1f, 4f, 1f, 0.4f, 1, true, 6, 2, 4, IrisBankStyle.SMOOTH,
            new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of());
    private static final int SEGMENTS_PER_STRETCH = 32;

    @Test
    public void anEmptyIndexCanBeQueriedAndThenPopulated() {
        ReachSegments segments = new ReachSegments(0, true);
        segments.coverChannels(-16, -16, 15, 15);
        ReachCursor cursor = new ReachCursor();
        for (ReachSegments.Scope scope : ReachSegments.Scope.values()) {
            segments.nearest(-1, -1, scope, cursor);
            assertTrue(cursor.waters.isEmpty());
        }
        segments.prepareChannels();
        assertTrue(segments.dry(-1, -1));

        Reach river = reach(1, TIER, new float[]{-4, -2, 0}, new float[]{-1, -1, -1}, new float[]{1, 2, 3});
        segments.addAll(river);
        segments.nearest(-1, -1, ReachSegments.Scope.WATERS, cursor);
        assertSame(river, cursor.channel.reach);
        assertEquals(1, cursor.channel.segment);
        assertEquals(0.5D, cursor.channel.t, 0D);
        assertEquals(2.5D, cursor.channel.halfWidth(), 0D);
    }

    @Test
    public void addingAnotherReachAfterAQueryRebuildsGeometry() {
        ReachSegments segments = new ReachSegments(1, true);
        ReachCursor cursor = new ReachCursor();
        Reach north = reach(1, TIER, new float[]{-4, 0, 4}, new float[]{-8, -8, -8}, new float[]{1, 1, 1});
        Reach south = reach(2, TIER, new float[]{-4, 0, 4}, new float[]{8, 8, 8}, new float[]{1, 2, 3});
        segments.addAll(north);
        segments.nearest(1, 8, ReachSegments.Scope.NEAREST, cursor);
        assertSame(north, cursor.nearest.reach);
        segments.addAll(south);
        segments.nearest(1, 8, ReachSegments.Scope.NEAREST, cursor);
        assertSame(south, cursor.nearest.reach);
        assertEquals(2.25D, cursor.nearest.halfWidth(), 0D);
        segments.nearest(1, -8, ReachSegments.Scope.NEAREST, cursor);
        assertSame(north, cursor.nearest.reach);
    }

    @Test
    public void coveredChannelLookupsMatchTheFullScan() {
        SplittableRandom random = new SplittableRandom(1337L);
        int hits = 0;
        for (int trial = 0; trial < 40; trial++) {
            int originX = random.nextInt(-2000, 2000) << 4;
            int originZ = random.nextInt(-2000, 2000) << 4;
            List<Reach> reaches = new ArrayList<>();
            int count = 1 + random.nextInt(12);
            for (int walk = 0; walk < count; walk++) {
                reaches.add(randomWalk(trial * 100L + walk, originX + 8, originZ + 8, random));
            }
            ReachSegments scanned = segments(reaches, originX, originZ);
            ReachSegments covered = segments(reaches, originX, originZ);
            covered.coverChannels(originX - 17, originZ - 17, originX + 32, originZ + 32);
            ReachCursor scan = new ReachCursor();
            ReachCursor cover = new ReachCursor();
            for (int z = originZ - 20; z <= originZ + 35; z++) {
                for (int x = originX - 20; x <= originX + 35; x++) {
                    ReachSegments.Scope scope = random.nextInt(4) == 0 ? ReachSegments.Scope.SHORE : ReachSegments.Scope.CHANNEL;
                    scanned.nearest(x, z, scope, scan);
                    covered.nearest(x, z, scope, cover);
                    String at = scope + " at " + x + "," + z;
                    assertSameChoice(at + " channel", scan.channel, cover.channel);
                    assertSameChoice(at + " bank", scan.bank, cover.bank);
                    assertSameChoice(at + " edge", scan.edge, cover.edge);
                    if (scan.channel.reach != null) {
                        hits++;
                    }
                }
            }
        }
        assertTrue("random walks cross the covered area, hits=" + hits, hits > 1000);
    }

    @Test
    public void watersAloneAreTheSameAsInAFullLookup() {
        SplittableRandom random = new SplittableRandom(77L);
        int wet = 0;
        for (int trial = 0; trial < 24; trial++) {
            int originX = random.nextInt(-2000, 2000) << 4;
            int originZ = random.nextInt(-2000, 2000) << 4;
            ReachSegments segments = new ReachSegments(16, true);
            int count = 1 + random.nextInt(5);
            for (int river = 0; river < count; river++) {
                segments.addAll(winding(trial * 100L + river, random.nextBoolean() ? TIER : contourTier(random.nextBoolean()), originX + 8, originZ + 8, random));
            }
            segments.coverChannels(originX - 17, originZ - 17, originX + 32, originZ + 32);
            ReachCursor full = new ReachCursor();
            ReachCursor waters = new ReachCursor();
            for (int z = originZ - 20; z <= originZ + 35; z++) {
                for (int x = originX - 20; x <= originX + 35; x++) {
                    segments.nearest(x, z, ReachSegments.Scope.CHANNEL, full);
                    segments.nearest(x, z, ReachSegments.Scope.WATERS, waters);
                    String at = " at " + x + "," + z + " in trial " + trial;
                    assertSameChoice("channel" + at, full.channel, waters.channel);
                    assertEquals("waters" + at, full.waters.size(), waters.waters.size());
                    for (int entry = 0; entry < full.waters.size(); entry++) {
                        ReachCursor.Choice expected = full.waters.get(entry);
                        assertSameChoice("water" + at, expected, held(waters.waters, expected.reach));
                    }
                    wet += full.waters.isEmpty() ? 0 : 1;
                }
            }
        }
        assertTrue("wet columns " + wet, wet > 1000);
    }

    @Test
    public void onePlaceIsHeldForEveryNumberWhateverIsDropped() {
        ReachCursor cursor = new ReachCursor();
        SplittableRandom random = new SplittableRandom(9L);
        List<Reach> reaches = new ArrayList<>();
        for (int river = 0; river < 12; river++) {
            reaches.add(randomWalk(river, 0, 0, random));
        }
        for (int known = 12; known > 0; known--) {
            cursor.reset(known, 1);
            for (int number = 0; number < known; number++) {
                cursor.waters.offer(number, reaches.get(number), 0, number, 0D, 4D + number, 0D, 0D);
                cursor.waters.offer(number, reaches.get(number), 0, number, 0D, 3D + number, 0D, 0D);
                cursor.waters.offer(number, reaches.get(number), 0, number, 0D, 9D + number, 0D, 0D);
            }
            assertEquals(known, cursor.waters.size());

            cursor.keepWet(water -> water.reach.id() % 3L != 0L);

            for (int number = 0; number < known; number++) {
                ReachCursor.Choice held = cursor.waters.held(number);
                assertEquals(number % 3 == 0, held == null);
                assertTrue(held == null || held.reach == reaches.get(number) && held.distance == 3D + number);
            }
        }
    }

    @Test
    public void shoreLookupsBesideContourRiversKeepTheNearestPlaceOfEveryStretch() {
        SplittableRandom random = new SplittableRandom(4242L);
        int stretches = 0;
        int wet = 0;
        for (int trial = 0; trial < 24; trial++) {
            int originX = random.nextInt(-2000, 2000) << 4;
            int originZ = random.nextInt(-2000, 2000) << 4;
            List<Reach> reaches = new ArrayList<>();
            int count = 1 + random.nextInt(4);
            for (int river = 0; river < count; river++) {
                HydrologyTier tier = switch (random.nextInt(4)) {
                    case 0 -> TIER;
                    case 1 -> contourTier(false);
                    default -> contourTier(true);
                };
                reaches.add(winding(trial * 100L + river, tier, originX + 8, originZ + 8, random));
            }
            ReachSegments segments = new ReachSegments(16, true);
            for (Reach reach : reaches) {
                segments.addAll(reach);
            }
            boolean contoured = reaches.stream().anyMatch(reach -> reach.tier().form().contoured());
            ReachCursor cursor = new ReachCursor();
            for (int z = originZ; z < originZ + 16; z++) {
                for (int x = originX; x < originX + 16; x++) {
                    segments.nearest(x, z, ReachSegments.Scope.SHORE, cursor);
                    Expected expected = new Expected(reaches, x, z);
                    String at = " at " + x + "," + z + " in trial " + trial;
                    assertPlaces("waters" + at, expected.waters, cursor.waters, false);
                    assertPlaces("banks" + at, expected.banks, cursor.contourBanks, false);
                    assertPlaces("stretches" + at, expected.stretches, cursor.valleyStretches, true);
                    // Among plain channels a wet column stops looking for banks and edges.
                    if (contoured || expected.waters.isEmpty()) {
                        assertPlace("bank" + at, expected.bank, cursor.bank);
                        if (expected.edge.distance <= ChunkWaterRaster.MAX_SHORE_DISTANCE) {
                            assertPlace("edge" + at, expected.edge, cursor.edge);
                        }
                    }
                    stretches += expected.stretches.size();
                    wet += expected.waters.isEmpty() ? 0 : 1;
                }
            }
        }
        assertTrue("valley stretches seen " + stretches, stretches > 10_000);
        assertTrue("wet columns " + wet, wet > 200);
    }

    @Test
    public void gpuRetainsEveryCompetingShoreAndOverlappingWater() throws InterruptedException {
        org.junit.Assume.assumeTrue(Runtime.version().feature() >= 25 && GridCompute.enabled());
        try (GridCompute.Lease ignored = GridCompute.acquire()) {
            long deadline = System.nanoTime() + 15_000_000_000L;
            while (!GridCompute.canProjectRivers(1_000_000) && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            if (System.getProperty("os.name", "").startsWith("Mac") && "aarch64".equals(System.getProperty("os.arch"))) {
                assertTrue("GPU river self-check", GridCompute.canProjectRivers(1_000_000));
            } else {
                org.junit.Assume.assumeTrue(GridCompute.canProjectRivers(1_000_000));
            }
            for (int origin : new int[]{-29_900_003, -513, 0, 511, 29_900_003}) {
                checkDevice(origin, -origin + 13);
            }
        }
    }

    private static void checkDevice(int originX, int originZ) {
        ReachSegments cpu = new ReachSegments(128, true);
        ReachSegments device = new ReachSegments(128, true);
        // At the world border float rounding collapses consecutive points. Overlapping
        // reaches exercise the extra result words and the overflow fallback.
        for (int id = 0; id < 10; id++) {
            float[] xs = new float[97], zs = new float[97], widths = new float[97];
            for (int i = 0; i < xs.length; i++) {
                xs[i] = (float) ((double) originX + i - 40);
                zs[i] = (float) (originZ + id * 1.3 + 3 * Math.sin(i * 0.2 + id));
                widths[i] = (float) (5 + Math.cos(i * 0.16 + id));
            }
            Reach reach = reach(100 - id, id % 3 == 0 ? TIER : contourTier(id % 2 == 0), xs, zs, widths);
            cpu.addAll(reach);
            device.addAll(reach);
        }
        int x0 = originX - 36, z0 = originZ - 36;
        cpu.coverChannels(x0, z0, x0 + 87, z0 + 87);
        device.coverChannels(x0, z0, x0 + 87, z0 + 87);
        ReachCursor expected = new ReachCursor();
        ReachCursor found = new ReachCursor();
        int[] masks = device.chunkBanks(originX, originZ, 16);
        org.junit.Assert.assertNotNull(masks);
        for (int i = 0; i < 256; i++) {
            int x = originX + (i & 15), z = originZ + (i >> 4);
            cpu.nearest(x, z, ReachSegments.Scope.SHORE, expected);
            device.nearest(x, z, ReachSegments.Scope.SHORE, found, masks, i);
            assertSameChoice("bank", expected.bank, found.bank);
            assertSameChoice("edge", expected.edge, found.edge);
            compareWaters(expected.waters, found.waters);
            compareWaters(expected.contourBanks, found.contourBanks);
            compareWaters(expected.valleyStretches, found.valleyStretches);
        }
        if (GridCompute.bankTiles() != null) {
            var request = device.beginBanks(originX, originZ);
            org.junit.Assert.assertNotNull(request);
            // Allow the worker and the driver to start before testing the nonblocking result.
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (!request.ready() && System.nanoTime() < deadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(100_000);
            }
            int[] batched = device.finishBanks(request);
            org.junit.Assert.assertArrayEquals(masks, batched);
        }
        assertTrue("channel dispatch", device.prepareChannels());
        int columns = 0;
        for (int z = z0; z < z0 + 88; z++) {
            for (int x = x0; x < x0 + 88; x++) {
                cpu.nearest(x, z, ReachSegments.Scope.WATERS, expected);
                if (device.dry(x, z)) assertTrue(expected.waters.isEmpty());
                device.nearest(x, z, ReachSegments.Scope.WATERS, found);
                compareWaters(expected.waters, found.waters);
                assertSameChoice("channel", expected.channel, found.channel);
                if (found.waters.size() > 3) columns++;
            }
        }
        assertTrue("overlapping channels", columns > 100);
    }

    private static void compareWaters(ReachCursor.Waters expected, ReachCursor.Waters found) {
        assertEquals(expected.size(), found.size());
        for (int i = 0; i < expected.size(); i++) {
            assertSameChoice("water " + i, expected.get(i), found.get(i));
        }
    }

    private static ReachCursor.Choice held(ReachCursor.Waters waters, Reach reach) {
        for (int entry = 0; entry < waters.size(); entry++) {
            if (waters.get(entry).reach.id() == reach.id()) {
                return waters.get(entry);
            }
        }
        throw new AssertionError("Nothing held for reach " + reach.id());
    }

    private static void assertPlaces(String what, Map<List<Long>, Place> expected, ReachCursor.Waters actual, boolean split) {
        assertEquals(what, expected.size(), actual.size());
        for (int entry = 0; entry < actual.size(); entry++) {
            ReachCursor.Choice choice = actual.get(entry);
            long stretch = split ? choice.segment / SEGMENTS_PER_STRETCH : 0L;
            assertPlace(what, expected.get(List.of(choice.reach.id(), stretch)), choice);
        }
    }

    private static void assertPlace(String what, Place expected, ReachCursor.Choice actual) {
        assertSame(what, expected.reach, actual.reach);
        assertEquals(what, Double.doubleToLongBits(expected.distance), Double.doubleToLongBits(actual.distance));
        if (expected.reach != null) {
            assertEquals(what, expected.segment, actual.segment);
            assertEquals(what, Double.doubleToLongBits(expected.t), Double.doubleToLongBits(actual.t));
        }
    }

    private static final class Place {
        private Reach reach;
        private int segment;
        private double t;
        private double distance = Double.POSITIVE_INFINITY;

        private void offer(Reach candidate, int candidateSegment, double candidateT, double candidateDistance) {
            if (candidateDistance < distance || candidateDistance == distance && (candidate.id() < reach.id()
                    || candidate.id() == reach.id() && candidateSegment < segment)) {
                reach = candidate;
                segment = candidateSegment;
                t = candidateT;
                distance = candidateDistance;
            }
        }
    }

    /** What a column sees when every segment is measured. */
    private static final class Expected {
        private final Map<List<Long>, Place> waters = new HashMap<>();
        private final Map<List<Long>, Place> banks = new HashMap<>();
        private final Map<List<Long>, Place> stretches = new HashMap<>();
        private final Place bank = new Place();
        private final Place edge = new Place();

        private Expected(List<Reach> reaches, int x, int z) {
            for (Reach reach : reaches) {
                for (int segment = 0; segment + 1 < reach.xs().length; segment++) {
                    measure(reach, segment, x, z);
                }
            }
        }

        private void measure(Reach reach, int segment, double x, double z) {
            double ax = reach.xs()[segment];
            double az = reach.zs()[segment];
            double dx = reach.xs()[segment + 1] - ax;
            double dz = reach.zs()[segment + 1] - az;
            double length = dx * dx + dz * dz;
            double t = length == 0D ? 0D : Math.clamp(((x - ax) * dx + (z - az) * dz) / length, 0D, 1D);
            double offsetX = x - (ax + t * dx);
            double offsetZ = z - (az + t * dz);
            double distance = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);
            float startWidth = reach.halfWidth()[segment];
            float endWidth = reach.halfWidth()[segment + 1];
            double width = startWidth + t * (endWidth - startWidth);
            HydrologyTier tier = reach.tier();
            boolean contoured = tier.form().contoured();
            float startWet = contoured ? tier.wetHalfWidth(startWidth) + ContourBanks.LEVEE_WIDTH : startWidth;
            float endWet = contoured ? tier.wetHalfWidth(endWidth) + ContourBanks.LEVEE_WIDTH : endWidth;
            double band = width + tier.bankReach(Math.max(startWidth, endWidth));
            if (distance <= startWet + t * (endWet - startWet)) {
                waters.computeIfAbsent(List.of(reach.id(), 0L), key -> new Place()).offer(reach, segment, t, distance);
            } else if (distance <= band) {
                bank.offer(reach, segment, t, distance);
            }
            if (contoured && distance <= band) {
                banks.computeIfAbsent(List.of(reach.id(), 0L), key -> new Place()).offer(reach, segment, t, distance);
                if (tier.form().hasValley()) {
                    stretches.computeIfAbsent(List.of(reach.id(), (long) (segment / SEGMENTS_PER_STRETCH)), key -> new Place())
                            .offer(reach, segment, t, distance);
                }
            }
            edge.offer(reach, segment, t, distance - width);
        }
    }

    private static HydrologyTier contourTier(boolean valley) {
        HydrologyTier.Form form = TierForms.contoured(HydrologyTier.Contour.DEFAULT, HydrologyTier.Bed.DEFAULT, true, HydrologyTier.Bars.DEFAULT,
                HydrologyTier.Rocks.DEFAULT, HydrologyTier.Riverbed.DEFAULT,
                valley ? new HydrologyTier.Valley(true, 4f, 1.2f, 0.24f, 0.5f, 0.22f, 30f, 4f) : HydrologyTier.Valley.DEFAULT, false);
        return new HydrologyTier("contour", 0f, 1f, 8f, 1f, 0.4f, 1, true, 6, 2, 4, IrisBankStyle.SMOOTH, TIER.estuary(), TIER.delta(),
                TIER.materials(), "water", List.of(), form);
    }

    /** A river of about one point per block that turns back on itself, as {@link ReachStyle#RUN} water of changing width. */
    private static Reach winding(long id, HydrologyTier tier, int centerX, int centerZ, SplittableRandom random) {
        int points = 60 + random.nextInt(400);
        float[] xs = new float[points];
        float[] zs = new float[points];
        float[] halfWidth = new float[points];
        double x = centerX + random.nextDouble(-90D, 90D);
        double z = centerZ + random.nextDouble(-90D, 90D);
        double course = random.nextDouble(2D * Math.PI);
        double turn = random.nextDouble(0.03D, 0.12D);
        double width = random.nextDouble(1D, 7D);
        for (int point = 0; point < points; point++) {
            xs[point] = (float) x;
            zs[point] = (float) z;
            halfWidth[point] = (float) (width * (1D + 0.4D * Math.sin(point * 0.05D)));
            double heading = course + 1.9D * Math.sin(point * turn);
            x += Math.cos(heading) * 1.1D;
            z += Math.sin(heading) * 1.1D;
        }
        return reach(id, tier, xs, zs, halfWidth);
    }

    private static void assertSameChoice(String what, ReachCursor.Choice expected, ReachCursor.Choice actual) {
        assertSame(what, expected.reach, actual.reach);
        assertEquals(what, expected.segment, actual.segment);
        assertEquals(what, expected.index, actual.index);
        assertEquals(what, Double.doubleToLongBits(expected.t), Double.doubleToLongBits(actual.t));
        assertEquals(what, Double.doubleToLongBits(expected.distance), Double.doubleToLongBits(actual.distance));
    }

    private static ReachSegments segments(List<Reach> reaches, int originX, int originZ) {
        ReachSegments segments = new ReachSegments(16);
        for (Reach reach : reaches) {
            segments.addNear(reach, originX - 1f, originZ - 1f, originX + 16f, originZ + 16f, ChunkWaterRaster.MAX_SHORE_DISTANCE + 1f);
        }
        return segments;
    }

    private static Reach randomWalk(long id, int centerX, int centerZ, SplittableRandom random) {
        int points = 2 + random.nextInt(30);
        float[] xs = new float[points];
        float[] zs = new float[points];
        float[] halfWidth = new float[points];
        xs[0] = centerX + (float) random.nextDouble(-60D, 60D);
        zs[0] = centerZ + (float) random.nextDouble(-60D, 60D);
        halfWidth[0] = (float) random.nextDouble(0.5D, 9D);
        for (int point = 1; point < points; point++) {
            xs[point] = xs[point - 1] + (float) random.nextDouble(-12D, 12D);
            zs[point] = zs[point - 1] + (float) random.nextDouble(-12D, 12D);
            halfWidth[point] = random.nextInt(8) == 0 ? halfWidth[point - 1] : (float) random.nextDouble(0.5D, 9D);
        }
        return reach(id, TIER, xs, zs, halfWidth);
    }

    private static Reach reach(long id, HydrologyTier tier, float[] xs, float[] zs, float[] halfWidth) {
        int points = xs.length;
        int[] grade = new int[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        Arrays.fill(grade, 64);
        Arrays.fill(depth, 1f);
        Arrays.fill(style, ReachStyle.RUN);
        return new Reach(id, tier, -1L, xs, zs, grade, halfWidth, depth, style, 100f);
    }
}
