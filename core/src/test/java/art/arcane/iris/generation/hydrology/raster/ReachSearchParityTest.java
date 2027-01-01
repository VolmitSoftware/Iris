package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.raster.ReachSegments.Scope;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.zip.CRC32C;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** What a cursor holds after a lookup, and in which order. Banks that lie equally near are settled by that order. */
public class ReachSearchParityTest {
    private static final int NETWORKS = 24;
    private static final int SIDE = 32;
    private static final int COVERED_HALO = 20;
    private static final int MASK_ROWS = 4;
    private static final int[] ORIGINS = {-29_900_000, -4_096, -16, 0, 512, 29_900_000};
    private static final Scope[] ROWS = {Scope.SHORE, Scope.WATERS, Scope.CHANNEL, Scope.NEAREST, Scope.SHORE};
    private static final HydrologyTier PLAIN = ReachSegmentsTest.TIER;
    private static final HydrologyTier BANKS = ReachSegmentsTest.contourTier(false);
    private static final HydrologyTier VALLEY = ReachSegmentsTest.contourTier(true);
    private static final List<HydrologyTier> TIERS = List.of(PLAIN, BANKS, VALLEY);
    /** One line for each network: its number, a checksum for each entry of {@link #ROWS}, and one for the scattered lookups. */
    private static final List<String> RESULTS = List.of(
            "0 e937f773 3f106e88 2e4d9c35 53659b7b 15a0b4ea d4b0dce6",
            "1 83f5961a ee2f3b76 5750b4ea 79de2be9 bbd685d4 ebbaff2e",
            "2 45743cbf 9a8c09ed 915e2eab e149627e 85ac630b de571241",
            "3 363cf748 e13f7d1c 6929e1c1 a764ae93 7052661f 8aed9c16",
            "4 69d93ce3 1cbbab34 279b9e76 977c65a5 53de9a2d 287827cd",
            "5 1bbfdff6 f19c411e e8a7058a 05461c41 89239df1 9a035e9e",
            "6 598ea701 1c424e27 804b9a70 30c77bbe ec2776ac e92922e4",
            "7 94947e3e e50bd017 0fd7fab9 74407e0e 9984f403 c0c93772",
            "8 e84f830c bdbe183c 0d34b284 76f76799 d6ee09a8 96d13118",
            "9 4ab1ffa8 78cdc2e1 e178f042 4bdeb0b5 368d3f56 c0f23f62",
            "10 bb3742d8 70dcc664 657e8c4a 20e18fc9 9770e42a 8ae04b00",
            "11 5fabb28c 98fd37e4 e08b7cfa 0b35368c 6f57fee1 92ec7cf1",
            "12 e33b0eb0 2626e3d3 b0f33716 8ff7196d 15f1c04d 59b7d07e",
            "13 04c9f986 98bab776 06794d7a 09feb863 5c1715ef 3b21c4be",
            "14 fff20fcb dfc97dfb 27bf9269 0ea414e7 516117bd 1a147c51",
            "15 79686211 35e34445 441fa5bd 5a02b96e 8e02df8c 97740cca",
            "16 6490e94b 9ac359db 363f66ab 8d466c86 4f5ec443 09fa8299",
            "17 c533e9b7 cfead368 7d7b4477 69890b63 e8007faf 490f2bfc",
            "18 a3e6242f e7874e94 c2f92915 fb30ec21 4da93fe8 1ce97a10",
            "19 e5e6258c c2dbfcfb 9e5ea4bb 41c9d31e 62b1fefc 87fb791e",
            "20 decc1897 fbe44d12 55084f20 fbc4a7b5 d875d575 4bcde550",
            "21 4c600c31 7376fc19 60ae67bc 9f89a038 7ddcbca6 12f4f1dc",
            "22 afed7c01 d7019ca0 ddaacec6 c50a9509 84e030fb a87cc208",
            "23 1e7b6e72 87f59dad 202a2c58 2085da3d dacccd34 6ba6c718");

    @Test
    public void everyLookupKeepsItsResultAndItsOrder() {
        SplittableRandom random = new SplittableRandom(20_270_101L);
        Lookups lookups = new Lookups();
        List<String> results = new ArrayList<>();
        for (int network = 0; network < NETWORKS; network++) {
            int originX = ORIGINS[random.nextInt(ORIGINS.length)];
            int originZ = ORIGINS[random.nextInt(ORIGINS.length)];
            List<Reach> rivers = rivers(originX + SIDE / 2, originZ + SIDE / 2, random);
            boolean spreading = random.nextInt(6) != 0;
            ReachSegments open = table(spreading, rivers);
            ReachSegments covered = near(spreading, rivers, originX, originZ);
            covered.coverChannels(originX - COVERED_HALO, originZ - COVERED_HALO, originX + SIDE + COVERED_HALO - 1, originZ + SIDE + COVERED_HALO - 1);
            StringBuilder line = new StringBuilder().append(network);
            for (Scope scope : ROWS) {
                // Two columns more than the cover, so some lookups fall outside it.
                int halo = scope == Scope.WATERS ? COVERED_HALO + 2 : 0;
                line.append(' ').append(lookups.rows(covered, scope, originX - halo, originZ - halo, SIDE + 2 * halo));
            }
            line.append(' ').append(lookups.scattered(open, covered, masks(rivers, random), originX, originZ, random));
            results.add(line.toString());
        }
        String seen = lookups.wet + " wet columns, " + lookups.stretches + " valley stretches, " + lookups.farEdges + " edges past the shore";
        assertEquals(seen + "\n" + String.join("\n", results) + "\n", RESULTS, results);
        assertTrue(seen, lookups.wet > 1_000 && lookups.stretches > 1_000 && lookups.farEdges > 100);
    }

    @Test
    public void waterIsFoundOnALongSegmentThatStartsFarAway() {
        ReachSegments segments = table(ReachSegmentsTest.reach(1, PLAIN, new float[]{-10, 10, -10, -10}, new float[]{-3, -3, 2, 3}, new float[]{4, 4, 4, 4}));
        segments.coverChannels(-8, -8, 7, 7);
        ReachCursor cursor = new ReachCursor();
        for (int query = 0; query < 2; query++) {
            segments.nearest(0, 0, Scope.WATERS, cursor);
            assertEquals(1, cursor.channel.segment);
            assertEquals(2D / Math.sqrt(17D), cursor.channel.distance, 1E-12D);
        }
    }

    @Test
    public void aPlainBankIsFoundBesideTheWaterOfAContourRiver() {
        Reach wet = straight(1, VALLEY, 0f, 1f);
        Reach plain = straight(2, PLAIN, 4f, 1f);
        ReachSegments segments = table(wet, plain);
        ReachCursor cursor = new ReachCursor();
        for (int query = 0; query < 2; query++) {
            segments.nearest(0, 0, Scope.SHORE, cursor);
            assertSame(wet, cursor.channel.reach);
            assertSame(plain, cursor.bank.reach);
            assertPlace(0, 4D, cursor.bank);
        }
    }

    /** The limit of a segment has no margin for rounding, so a corner that the hint already holds counts as past it. */
    @Test
    public void theHintKeepsTheEdgeAtACorner() {
        Reach corner = ReachSegmentsTest.reach(1, PLAIN, new float[]{10, 5, 20}, new float[]{4, 2, 2}, new float[]{1f, 1.25f, 1.25f});
        ReachSegments segments = table(corner, distant());
        ReachCursor fresh = new ReachCursor();
        segments.nearest(0, 0, Scope.SHORE, fresh);
        assertPlace(0, Math.sqrt(29D) - 1.25D, fresh.edge);
        ReachCursor warm = new ReachCursor();
        segments.nearest(20, 0, Scope.SHORE, warm);
        assertEquals(1, warm.edge.segment);
        segments.nearest(0, 0, Scope.SHORE, warm);
        assertPlace(1, Math.sqrt(29D) - 1.25D, warm.edge);
        assertSame(corner, warm.edge.reach);
    }

    @Test
    public void droppedWaterFollowsTheChannelInTheNextLookup() {
        Reach north = straight(1, VALLEY, -2f, 1f);
        Reach south = straight(2, VALLEY, 2f, 1f);
        ReachSegments segments = table(north, south);
        ReachCursor cursor = new ReachCursor();
        segments.nearest(0, 0, Scope.SHORE, cursor);
        assertOrder(cursor.waters, north, south);
        assertSame(north, cursor.channel.reach);
        assertNull(cursor.bank.reach);

        cursor.keepWet(water -> water.reach != north);
        assertOrder(cursor.waters, south);
        assertSame(south, cursor.channel.reach);
        assertSame(north, cursor.bank.reach);

        segments.nearest(0, 0, Scope.SHORE, cursor);
        assertOrder(cursor.waters, south, north);
        assertOrder(cursor.contourBanks, south, north);
        assertOrder(cursor.valleyStretches, south, north);
        assertSame(north, cursor.channel.reach);
    }

    @Test
    public void oneRunHoldsDifferentSegmentsForWaterBankAndEdge() {
        ReachSegments segments = table(ReachSegmentsTest.reach(1, VALLEY, new float[]{-16, 16, 16, -16}, new float[]{6, 6, 7, 7}, new float[]{1, 1, 5, 5}));
        ReachCursor cursor = new ReachCursor();
        for (int query = 0; query < 2; query++) {
            segments.nearest(0, 0, Scope.SHORE, cursor);
            assertPlace(0, 6D, cursor.bank);
            assertPlace(0, 6D, cursor.contourBanks.get(0));
            assertPlace(0, 6D, cursor.valleyStretches.get(0));
            assertPlace(2, 7D, cursor.channel);
            assertPlace(2, 2D, cursor.edge);
        }
    }

    @Test
    public void distancesThatRoundToTheSameValueGoToTheEarlierSegment() {
        ReachSegments segments = table(ReachSegmentsTest.reach(1, VALLEY, new float[]{2, 1, 1}, new float[]{0x1p-26f, 0x1p-26f, 0}, new float[]{1, 1, 1}));
        segments.coverChannels(-8, -8, 7, 7);
        ReachCursor cursor = new ReachCursor();
        segments.nearest(1, 0, Scope.SHORE, cursor);
        assertEquals(1, cursor.channel.segment);
        segments.nearest(0, 0, Scope.SHORE, cursor);
        assertPlace(0, 1D, cursor.channel);
        assertPlace(0, 0D, cursor.edge);
        assertPlace(0, 1D, cursor.contourBanks.get(0));
        assertPlace(0, 1D, cursor.valleyStretches.get(0));
        segments.nearest(1, 0, Scope.WATERS, cursor);
        assertEquals(1, cursor.channel.segment);
        segments.nearest(0, 0, Scope.WATERS, cursor);
        assertPlace(0, 1D, cursor.channel);
    }

    @Test
    public void theLastBankComesFirstAmongEqualBanks() {
        Reach north = straight(1, VALLEY, -6f, 1f);
        Reach south = straight(2, VALLEY, 6f, 1f);
        ReachSegments segments = table(north, south);
        ReachCursor fresh = new ReachCursor();
        segments.nearest(0, 0, Scope.SHORE, fresh);
        assertOrder(fresh.contourBanks, north, south);
        ReachCursor warm = new ReachCursor();
        segments.nearest(0, 1, Scope.SHORE, warm);
        segments.nearest(0, 0, Scope.SHORE, warm);
        assertOrder(warm.contourBanks, south, north);
        assertOrder(warm.valleyStretches, south, north);
        assertSame(north, warm.bank.reach);
        assertSame(north, warm.edge.reach);
    }

    @Test
    public void segmentsKeepTheirNumbersAcrossAGap() {
        Reach turning = ReachSegmentsTest.reach(1, VALLEY, new float[]{-8, 8, 100, 100, 8, -8}, new float[]{-6, -6, -6, 5, 5, 5}, new float[]{1, 1, 1, 1, 1, 1});
        ReachSegments segments = near(true, List.of(turning), 0, 0);
        ReachCursor cursor = new ReachCursor();
        for (int query = 0; query < 2; query++) {
            segments.nearest(0, 0, Scope.SHORE, cursor);
            assertPlace(4, 5D, cursor.bank);
            assertPlace(4, 5D, cursor.contourBanks.get(0));
            assertPlace(4, 4D, cursor.edge);
            assertEquals(3, cursor.bank.index);
        }
    }

    @Test
    public void anEdgeExactlyAtTheShoreLimitIsFound() {
        Reach plain = straight(1, PLAIN, -0x1.8p-20f, 1f + 0x1.8p-20f);
        ReachCursor cursor = new ReachCursor();
        table(plain, distant()).nearest(0, 33, Scope.SHORE, cursor);
        assertSame(plain, cursor.edge.reach);
        assertPlace(0, ChunkWaterRaster.MAX_SHORE_DISTANCE, cursor.edge);
    }

    @Test
    public void anEdgePastTheShoreLeadsTheNextLookup() {
        Reach far = straight(1, BANKS, 36f, 1f);
        Reach near = straight(2, BANKS, 35f, 1f);
        ReachSegments segments = table(far, near);
        ReachCursor cursor = new ReachCursor();
        segments.nearest(0, 0, Scope.SHORE, cursor);
        assertSame(near, cursor.edge.reach);
        assertPlace(0, 34D, cursor.edge);
        segments.nearest(0, 29, Scope.SHORE, cursor);
        assertOrder(cursor.contourBanks, near, far);
    }

    /** Reaches with one id count as one river in the table. The checksums hold that id, not the reach itself. */
    @Test
    public void theNearerOfTwoReachesWithOneIdIsHeld() {
        Reach far = straight(7, VALLEY, 3f, 4f);
        Reach near = straight(7, VALLEY, -1f, 4f);
        ReachSegments segments = table(far, near);
        segments.coverChannels(-8, -8, 7, 7);
        for (Scope scope : List.of(Scope.SHORE, Scope.CHANNEL, Scope.WATERS)) {
            ReachCursor cursor = new ReachCursor();
            segments.nearest(0, 0, scope, cursor);
            assertOrder(cursor.waters, near);
            assertSame(near, cursor.channel.reach);
            assertPlace(0, 1D, cursor.channel);
        }
    }

    private static void assertPlace(int segment, double distance, ReachCursor.Choice choice) {
        assertEquals(segment, choice.segment);
        assertEquals(distance, choice.distance, 0D);
    }

    private static void assertOrder(ReachCursor.Waters held, Reach... reaches) {
        assertEquals(reaches.length, held.size());
        for (int entry = 0; entry < reaches.length; entry++) {
            assertSame(reaches[entry], held.get(entry).reach);
        }
    }

    private static ReachSegments table(Reach... reaches) {
        return table(true, List.of(reaches));
    }

    private static ReachSegments table(boolean spreading, List<Reach> reaches) {
        ReachSegments segments = new ReachSegments(16, spreading);
        reaches.forEach(segments::addAll);
        return segments;
    }

    /** The segments an area takes from its rivers. Those too far away are left out, so the numbers of the rest have gaps. */
    private static ReachSegments near(boolean spreading, List<Reach> reaches, int minX, int minZ) {
        ReachSegments segments = new ReachSegments(16, spreading);
        for (Reach reach : reaches) {
            segments.addNear(reach, minX - 1f, minZ - 1f, minX + SIDE, minZ + SIDE, ChunkWaterRaster.MAX_SHORE_DISTANCE + 1f);
        }
        return segments;
    }

    private static Reach straight(long id, HydrologyTier tier, float z, float halfWidth) {
        return ReachSegmentsTest.reach(id, tier, new float[]{-8, 8}, new float[]{z, z}, new float[]{halfWidth, halfWidth});
    }

    /** A contour river out of reach, which makes the lookup weigh banks as it does beside contour rivers. */
    private static Reach distant() {
        return ReachSegmentsTest.reach(99, VALLEY, new float[]{10_000, 10_001}, new float[]{0, 0}, new float[]{1, 1});
    }

    /** Rivers of every kind, with few ids so that some share one, and copies that lie equally near. */
    private static List<Reach> rivers(int centerX, int centerZ, SplittableRandom random) {
        List<Reach> rivers = new ArrayList<>();
        int count = 1 + random.nextInt(5);
        for (int river = 0; river < count; river++) {
            long id = 1L + random.nextInt(12);
            Reach reach = random.nextInt(4) == 0 ? ReachSegmentsTest.randomWalk(id, centerX, centerZ, random)
                    : winding(id, TIERS.get(random.nextInt(TIERS.size())), centerX, centerZ, random);
            rivers.add(reach);
            switch (random.nextInt(4)) {
                case 0 -> rivers.add(stalled(reach));
                case 1 -> rivers.add(mirrored(id + 20L, reach, centerX));
                case 2 -> rivers.add(ReachSegmentsTest.reach(id + 40L, reach.tier(), reach.xs(), reach.zs(), reach.halfWidth()));
                default -> {
                }
            }
        }
        return rivers;
    }

    /** A river with a point about every block that turns back on itself. StrictMath gives every machine the same course. */
    private static Reach winding(long id, HydrologyTier tier, int centerX, int centerZ, SplittableRandom random) {
        int points = 60 + random.nextInt(300);
        boolean wholeBlocks = random.nextBoolean();
        float[] xs = new float[points];
        float[] zs = new float[points];
        float[] halfWidth = new float[points];
        double x = centerX - 40 + random.nextInt(81);
        double z = centerZ - 40 + random.nextInt(81);
        double course = random.nextInt(360);
        double turn = 0.03D + 0.01D * random.nextInt(10);
        double width = 1D + 0.25D * random.nextInt(24);
        for (int point = 0; point < points; point++) {
            xs[point] = (float) (wholeBlocks ? Math.rint(x) : x);
            zs[point] = (float) (wholeBlocks ? Math.rint(z) : z);
            halfWidth[point] = (float) (width * (1D + 0.4D * StrictMath.sin(point * 0.05D)));
            double heading = course + 1.9D * StrictMath.sin(point * turn);
            x += StrictMath.cos(heading) * 1.1D;
            z += StrictMath.sin(heading) * 1.1D;
        }
        return ReachSegmentsTest.reach(id, tier, xs, zs, halfWidth);
    }

    /** The same river with every third point on top of the one before it. */
    private static Reach stalled(Reach reach) {
        float[] xs = reach.xs().clone();
        float[] zs = reach.zs().clone();
        for (int point = 3; point < xs.length; point += 3) {
            xs[point] = xs[point - 1];
            zs[point] = zs[point - 1];
        }
        return ReachSegmentsTest.reach(reach.id(), reach.tier(), xs, zs, reach.halfWidth());
    }

    private static Reach mirrored(long id, Reach reach, int centerX) {
        float[] xs = reach.xs().clone();
        for (int point = 0; point < xs.length; point++) {
            xs[point] = 2f * centerX - xs[point];
        }
        return ReachSegmentsTest.reach(id, reach.tier(), xs, reach.zs(), reach.halfWidth());
    }

    /** Coarse masks for a few columns. A run has at least one segment, so a word for each segment is enough. */
    private static int[] masks(List<Reach> rivers, SplittableRandom random) {
        int segments = 0;
        for (Reach river : rivers) {
            segments += river.xs().length - 1;
        }
        int[] masks = new int[MASK_ROWS * segments];
        for (int run = 0; run < masks.length; run++) {
            masks[run] = switch (random.nextInt(4)) {
                case 0 -> 0;
                case 1 -> random.nextInt(1 << 16);
                default -> 0xFFFF;
            };
        }
        return masks;
    }

    /** One cursor for all tables, so a lookup can start from hints that belong to another one. */
    private static final class Lookups {
        private final ReachCursor cursor = new ReachCursor();
        private final CRC32C checksum = new CRC32C();
        private final ByteBuffer held = ByteBuffer.allocate(1 << 13);
        private int wet;
        private int stretches;
        private int farEdges;

        private String rows(ReachSegments segments, Scope scope, int minX, int minZ, int side) {
            for (int z = minZ; z < minZ + side; z++) {
                for (int x = minX; x < minX + side; x++) {
                    look(segments, x, z, scope, null, 0);
                }
            }
            return result();
        }

        private String scattered(ReachSegments open, ReachSegments covered, int[] masks, int originX, int originZ, SplittableRandom random) {
            for (int query = 0; query < 2_000; query++) {
                boolean betweenBlocks = random.nextInt(4) == 0;
                double x = originX - 60 + random.nextInt(SIDE + 120) + (betweenBlocks ? random.nextInt(8) / 8D : 0D);
                double z = originZ - 60 + random.nextInt(SIDE + 120) + (betweenBlocks ? random.nextInt(8) / 8D : 0D);
                Scope scope = ROWS[random.nextInt(ROWS.length)];
                boolean masked = scope == Scope.SHORE && random.nextBoolean();
                look(random.nextBoolean() ? open : covered, x, z, scope, masked ? masks : null, masked ? random.nextInt(MASK_ROWS) : 0);
            }
            return result();
        }

        private void look(ReachSegments segments, double x, double z, Scope scope, int[] masks, int row) {
            segments.nearest(x, z, scope, cursor, masks, row);
            addCursor();
            wet += cursor.waters.isEmpty() ? 0 : 1;
            stretches += scope == Scope.SHORE ? cursor.valleyStretches.size() : 0;
            farEdges += scope == Scope.SHORE && cursor.edge.reach != null && cursor.edge.distance > ChunkWaterRaster.MAX_SHORE_DISTANCE ? 1 : 0;
            if (scope != Scope.NEAREST) {
                // The raster drops channels whose water stops short, which changes the hints of the next lookup.
                cursor.keepWet(water -> (water.segment & 3) != 0);
                addCursor();
            }
        }

        private void addCursor() {
            add(cursor.channel);
            add(cursor.bank);
            add(cursor.edge);
            add(cursor.nearest);
            add(cursor.waters);
            add(cursor.contourBanks);
            add(cursor.valleyStretches);
        }

        private void add(ReachCursor.Waters waters) {
            add(waters.size());
            for (int entry = 0; entry < waters.size(); entry++) {
                add(waters.get(entry));
            }
        }

        private void add(ReachCursor.Choice choice) {
            add(choice.reach == null ? -1L : choice.reach.id());
            add(choice.segment);
            add(choice.index);
            add(Double.doubleToRawLongBits(choice.t));
            add(Double.doubleToRawLongBits(choice.distance));
            add(Double.doubleToRawLongBits(choice.x));
            add(Double.doubleToRawLongBits(choice.z));
        }

        private void add(long value) {
            if (!held.hasRemaining()) {
                checksum.update(held.flip());
                held.clear();
            }
            held.putLong(value);
        }

        private String result() {
            checksum.update(held.flip());
            held.clear();
            String result = String.format("%08x", checksum.getValue());
            checksum.reset();
            return result;
        }
    }
}
