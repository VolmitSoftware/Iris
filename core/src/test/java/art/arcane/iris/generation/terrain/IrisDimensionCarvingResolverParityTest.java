package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.world.IrisWorld;

import art.arcane.volmlib.util.math.Rarity;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.testsupport.Await;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.collection.KList;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.MockMakers;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class IrisDimensionCarvingResolverParityTest {
    private static final int MAX_CHILD_DEPTH = 32;
    private static final long CHILD_SEED_SALT = 0x9E3779B97F4A7C15L;

    @BeforeClass
    public static void setupBukkit() {
        BukkitTestServer.install();
    }

    @Test
    public void ceilingVariesBySeedAndPositionWithoutMovingTheFloorOrDivergingFromSnapshots() {
        var fixture = createFixture();
        var engine = fixture.engine;
        var dimension = engine.getDimension();
        doReturn(26).when(dimension).getCarvingCeilingVariation();
        var state = new IrisDimensionCarvingResolver.State();
        var snapshot = IrisDimensionCarvingResolver.snapshot(engine);
        var edge = state.ceiling(engine);
        var other = new CarvingCeiling(320, 26, 91);
        boolean higher = false, lower = false, changed = false, interleaved = false;
        for (int x = -96; x <= 96; x += 3) {
            boolean outside = false;
            for (int y = 293; y <= 347; y++) {
                int lookup = edge.lookupY(x, y, -17);
                changed |= lookup != other.lookupY(x, y, -17);
                higher |= y > 320 && lookup <= 320;
                lower |= y < 320 && lookup > 320;
                interleaved |= outside && lookup <= 320;
                outside |= lookup > 320;
                if (y % 5 != 0) continue;
                var actual = IrisDimensionCarvingResolver.resolveBiome(engine, x, y, -17, state);
                assertSame(actual, snapshot.resolveBiome(x, y, -17));
                assertTrue((actual != null) == (lookup <= 320));
            }
            assertTrue(edge.lookupY(x, -65, -17) == -65);
        }
        assertTrue(higher && lower && changed && interleaved);
    }

    @Test
    public void scopedSnapshotMatchesScalarRootsAndReadsRuntimeIdentityOnce() {
        Fixture fixture = createFixture();
        Map<String, IrisBiome> expected = new HashMap<>();
        for (int y = -80; y <= 340; y += 13) {
            for (int x = -17; x <= 17; x += 17) {
                expected.put(x + ":" + y, IrisDimensionCarvingResolver.resolveBiome(
                        fixture.engine, x, y, -23, new IrisDimensionCarvingResolver.State()));
            }
        }
        clearInvocations(fixture.engine);
        IrisDimensionCarvingResolver.Snapshot snapshot = IrisDimensionCarvingResolver.snapshot(fixture.engine);
        for (int y = -80; y <= 340; y += 13) {
            for (int x = -17; x <= 17; x += 17) {
                assertSame(expected.get(x + ":" + y), snapshot.resolveBiome(x, y, -23));
            }
        }
        verify(fixture.engine).getDimension();
        verify(fixture.engine).getData();
    }

    @Test
    public void everyHeightOfABandHasTheBiomeTheBandWasResolvedFor() {
        for (Fixture fixture : List.of(createFixture(), createMixedDepthFixture())) {
            for (int variation : new int[]{0, 26}) {
                IrisDimension dimension = fixture.engine.getDimension();
                doReturn(variation).when(dimension).getCarvingCeilingVariation();
                IrisDimensionCarvingResolver.Snapshot snapshot = IrisDimensionCarvingResolver.snapshot(fixture.engine);
                IrisDimensionCarvingResolver.State scalar = new IrisDimensionCarvingResolver.State();
                int bands = 0;
                int heights = 0;
                for (int x = -48; x <= 48; x += 7) {
                    for (int from = -90; from <= 360; from += 45) {
                        HeightBand band = new HeightBand();
                        IrisBiome biome = snapshot.resolveBiome(x, from, 11, band);
                        assertTrue(band.contains(from));
                        bands++;
                        for (int y = -90; y <= 360; y++) {
                            if (band.contains(y)) {
                                heights++;
                                assertSame("From " + from + " at " + x + "," + y, IrisDimensionCarvingResolver.resolveBiome(
                                        fixture.engine, x, y, 11, scalar), biome);
                            }
                        }
                    }
                }
                assertTrue(heights + " heights in " + bands + " bands", heights > bands * 20);
            }
        }
    }

    @Test
    public void aBandEndsWhereARootOrAChildStartsAndCoversOneHeightUnderAnExpression() {
        Fixture fixture = createFixture();
        IrisDimension dimension = fixture.engine.getDimension();
        IrisDimensionCarvingEntry parent = spy(dimension.getCarvingEntryIndex().get("root-low"));
        parent.setWorldYRange(new IrisRange(-64.5, 100.5));
        parent.setChildRecursionDepth(1);
        parent.setChildren(new KList<>("child-a"));
        dimension.getCarvingEntryIndex().get("child-a").setWorldYRange(new IrisRange(-20, 20));
        CNG generator = mock(CNG.class);
        doReturn(0.5D).when(generator).noiseFast2D(anyDouble(), anyDouble());
        doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
        doReturn(new KList<>(List.of(parent))).when(dimension).getCarving();
        dimension.getCarvingEntryIndex().put("root-low", parent);

        assertBand(fixture, 0, -20, 20);
        assertBand(fixture, 50, 21, 100);
        assertBand(fixture, -30, -64, -21);
        assertBand(fixture, -65, Integer.MIN_VALUE, -65);
        assertBand(fixture, 200, 101, Integer.MAX_VALUE);
        parent.getChildStyle().setExpression("live-height");
        assertBand(fixture, 0, 0, 0);
    }

    private static void assertBand(Fixture fixture, int y, int lowest, int highest) {
        HeightBand band = new HeightBand();
        IrisDimensionCarvingResolver.snapshot(fixture.engine).resolveBiome(7, y, 9, band);
        assertTrue(band.contains(lowest));
        assertTrue(band.contains(highest));
        assertTrue(lowest == Integer.MIN_VALUE || !band.contains(lowest - 1));
        assertTrue(highest == Integer.MAX_VALUE || !band.contains(highest + 1));
    }

    @Test
    public void scopedSnapshotsBindReplacementRuntimeWithoutSharingPriorResults() {
        Fixture first = createFixture();
        Fixture replacement = createMixedDepthFixture();
        IrisBiome expectedFirst = IrisDimensionCarvingResolver.resolveBiome(first.engine, -17, 80, 23, null);
        IrisBiome expectedReplacement = IrisDimensionCarvingResolver.resolveBiome(replacement.engine, -17, 80, 23, null);
        assertSame(expectedFirst, IrisDimensionCarvingResolver.snapshot(first.engine).resolveBiome(-17, 80, 23));
        doReturn(replacement.engine.getData()).when(first.engine).getData();
        doReturn(replacement.engine.getDimension()).when(first.engine).getDimension();
        doReturn(replacement.engine.getSeedManager()).when(first.engine).getSeedManager();
        assertSame(expectedReplacement, IrisDimensionCarvingResolver.snapshot(first.engine).resolveBiome(-17, 80, 23));
    }

    @Test
    public void aSnapshotKeepsItsDimensionWhenItsThreadResolvesForAnotherOne() {
        Fixture first = createFixture();
        Fixture other = createMixedDepthFixture();
        PackRuntime runtime = mock(PackRuntime.class);
        IrisDimensionCarvingResolver.State shared = new IrisDimensionCarvingResolver.State();
        doReturn(shared).when(runtime).carvingResolverState();
        doReturn(PackRuntime.forPack(first.engine.getData())).when(runtime).scopeFor(any());
        doReturn(runtime).when(first.engine).getPackRuntime();
        IrisDimensionCarvingResolver.State alone = new IrisDimensionCarvingResolver.State();
        IrisDimensionCarvingResolver.State otherAlone = new IrisDimensionCarvingResolver.State();
        IrisDimensionCarvingResolver.Snapshot snapshot = IrisDimensionCarvingResolver.snapshot(first.engine);

        for (int y = -60; y <= 320; y += 19) {
            for (int x = -64; x <= 64; x += 16) {
                assertSame(IrisDimensionCarvingResolver.resolveBiome(first.engine, x, y, 23, alone), snapshot.resolveBiome(x, y, 23));
                assertSame(IrisDimensionCarvingResolver.resolveBiome(other.engine, x, y, 23, otherAlone),
                        IrisDimensionCarvingResolver.resolveBiome(other.engine, x, y, 23, shared));
            }
        }
    }

    @Test
    public void scopedSnapshotsKeepExpressionSamplingPerImplicitCell() {
        for (boolean fracture : new boolean[]{false, true}) {
            Fixture fixture = createFixture();
            IrisDimension dimension = fixture.engine.getDimension();
            IrisDimensionCarvingEntry parent = spy(dimension.getCarvingEntryIndex().get("root-low"));
            parent.setChildRecursionDepth(1);
            if (fracture) {
                parent.getChildStyle().setFracture(new IrisGeneratorStyle().setExpression("live-height"));
            } else {
                parent.getChildStyle().setExpression("live-height");
            }
            KList<IrisDimensionCarvingEntry> entries = new KList<>(dimension.getCarving());
            entries.set(0, parent);
            doReturn(entries).when(dimension).getCarving();
            dimension.getCarvingEntryIndex().put("root-low", parent);
            CNG generator = mock(CNG.class);
            doReturn(0.5D, 0D).when(generator).noiseFast2D(-17D, 23D);
            doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
            IrisDimensionCarvingResolver.Snapshot snapshot = IrisDimensionCarvingResolver.snapshot(fixture.engine);

            assertSame(fixture.engine.getData().getBiomeLoader().load("root-low"), snapshot.resolveBiome(-17, 40, 23));
            assertSame(fixture.engine.getData().getBiomeLoader().load("root-low"), snapshot.resolveBiome(-17, 41, 23));
            verify(generator, times(2)).noiseFast2D(-17D, 23D);
        }
    }

    @Test
    public void extremeChildRarityRemainsReachableWithOneNoiseSample() {
        Fixture fixture = createFixture();
        Engine engine = fixture.engine;
        IrisData data = engine.getData();
        IrisBiome rare = data.getBiomeLoader().load("child-a");
        IrisBiome common = data.getBiomeLoader().load("child-b");
        IrisBiome parentBiome = data.getBiomeLoader().load("root-low");
        doReturn(Integer.MAX_VALUE).when(rare).getRarity();
        doReturn(1).when(common).getRarity();
        doReturn(2).when(parentBiome).getRarity();
        IrisDimensionCarvingEntry parent = spy(engine.getDimension().getCarvingEntryIndex().get("root-low"));
        parent.setChildRecursionDepth(1);
        CNG generator = mock(CNG.class);
        doReturn(0.5D).when(generator).noiseFast2D(-17D, 23D);
        doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));

        IrisDimensionCarvingEntry selected = IrisDimensionCarvingResolver.resolveFromRoot(
                engine, parent, -17, -1500, 23, new IrisDimensionCarvingResolver.State());

        assertSame(engine.getDimension().getCarvingEntryIndex().get("child-a"), selected);
        verify(generator).noiseFast2D(-17D, 23D);
        verify(generator, never()).fit2D(anyInt(), anyInt(), anyDouble(), anyDouble());
    }

    @Test
    public void childWorldYBandIsCheckedAndCachedPerHeight() {
        Fixture fixture = createFixture();
        IrisDimensionCarvingEntry parent = spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low"));
        parent.setChildRecursionDepth(1);
        parent.setChildren(new KList<>("child-a"));
        IrisDimensionCarvingEntry child = fixture.engine.getDimension().getCarvingEntryIndex().get("child-a");
        child.setWorldYRange(new IrisRange(-20, 20));
        CNG generator = mock(CNG.class);
        doReturn(0.5D).when(generator).noiseFast2D(anyDouble(), anyDouble());
        doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
        assertSame(child, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, 7, 0, 9, state));
        assertSame(parent, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, 7, 30, 9, state));
        assertSame(child, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, 7, 0, 9, state));
    }

    @Test
    public void climbingAColumnSamplesChildrenOncePerSideOfABandAndMatchesFreshResolutions() {
        for (IrisRange band : new IrisRange[]{new IrisRange(-20, 20), new IrisRange(-20.5, 19.25), new IrisRange(20, -20), new IrisRange(400, 500)}) {
            Fixture fixture = createFixture();
            IrisDimensionCarvingEntry parent = spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low"));
            parent.setChildRecursionDepth(1);
            parent.setChildren(new KList<>("child-a"));
            fixture.engine.getDimension().getCarvingEntryIndex().get("child-a").setWorldYRange(band);
            CNG generator = mock(CNG.class);
            doReturn(0.5D).when(generator).noiseFast2D(anyDouble(), anyDouble());
            doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
            Map<Integer, IrisDimensionCarvingEntry> fresh = new HashMap<>();
            for (int y = -64; y <= 120; y++) {
                fresh.put(y, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, 7, y, 9, new IrisDimensionCarvingResolver.State()));
            }
            clearInvocations(generator);
            IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

            for (int y = -64; y <= 120; y++) {
                assertSame(fresh.get(y), IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, 7, y, 9, state));
            }
            verify(generator, atMost(3)).noiseFast2D(7D, 9D);
        }
    }

    @Test
    public void rootsWithoutSelectableChildrenResolveToThemselvesWithoutSampling() {
        for (List<String> children : List.of(List.<String>of(), List.of("missing-child"))) {
            Fixture fixture = createFixture();
            IrisDimensionCarvingEntry parent = spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low"));
            parent.setChildRecursionDepth(3);
            parent.setChildren(new KList<>(children));
            CNG generator = mock(CNG.class);
            doReturn(0.5D).when(generator).noiseFast2D(anyDouble(), anyDouble());
            doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
            IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

            for (int worldY = -80; worldY < 140; worldY += 13) {
                for (int x = -20; x < 20; x += 3) {
                    for (int z = -20; z < 20; z += 7) {
                        assertSame(legacyResolveFromRoot(fixture.engine, parent, x, worldY, z),
                                IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, x, worldY, z, state));
                        assertSame(parent, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, x, worldY, z, state));
                    }
                }
            }

            verify(generator, never()).noiseFast2D(anyDouble(), anyDouble());
        }
    }

    @Test
    public void repeatedColumnResolutionSamplesChildrenOnceAcrossHeights() {
        Fixture fixture = createFixture();
        IrisDimensionCarvingEntry parent = spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low"));
        parent.setChildRecursionDepth(1);
        CNG generator = mock(CNG.class);
        doReturn(0.5D).when(generator).noiseFast2D(anyDouble(), anyDouble());
        doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
        IrisDimensionCarvingEntry child = fixture.engine.getDimension().getCarvingEntryIndex().get("child-a");
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

        for (int height = 0; height < 16; height++) {
            for (int x = -16; x < 0; x++) {
                for (int z = 0; z < 16; z++) {
                    assertSame(child, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, x, -1500, z, state));
                }
            }
        }

        verify(generator, times(256)).noiseFast2D(anyDouble(), anyDouble());
    }

    @Test
    public void columnsAskedAgainUnderAnotherRootKeepTheirAnswer() {
        Fixture fixture = createFixture();
        CNG generator = mock(CNG.class);
        doAnswer((InvocationOnMock call) -> Math.floorMod((int) (call.<Double>getArgument(0) * 31D + call.<Double>getArgument(1) * 17D), 100) / 100D)
                .when(generator).noiseFast2D(anyDouble(), anyDouble());
        List<IrisDimensionCarvingEntry> roots = List.of(
                spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low")),
                spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-high")));
        for (IrisDimensionCarvingEntry root : roots) {
            root.setChildRecursionDepth(1);
            doReturn(generator).when(root).getChildrenGenerator(anyLong(), any(PackRuntime.class));
        }
        Map<List<Integer>, IrisDimensionCarvingEntry> fresh = new HashMap<>();
        for (int root = 0; root < roots.size(); root++) {
            for (int x = -3; x < 19; x++) {
                for (int z = -3; z < 19; z++) {
                    fresh.put(List.of(root, x, z), IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, roots.get(root), x, -1500, z,
                            new IrisDimensionCarvingResolver.State()));
                }
            }
        }
        clearInvocations(generator);
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

        for (int pass = 0; pass < 3; pass++) {
            for (int root = 0; root < roots.size(); root++) {
                for (int x = -3; x < 19; x++) {
                    for (int z = -3; z < 19; z++) {
                        assertSame(fresh.get(List.of(root, x, z)),
                                IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, roots.get(root), x, -1500, z, state));
                    }
                }
            }
        }
        verify(generator, times(2 * 22 * 22)).noiseFast2D(anyDouble(), anyDouble());
    }

    @Test
    public void expressionChildStylesKeepSamplingTheCurrentContext() {
        for (boolean fracture : new boolean[]{false, true}) {
            Fixture fixture = createFixture();
            IrisDimensionCarvingEntry parent = spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low"));
            parent.setChildRecursionDepth(1);
            if (fracture) {
                parent.getChildStyle().setFracture(new IrisGeneratorStyle().setExpression("live-height"));
            } else {
                parent.getChildStyle().setExpression("live-height");
            }
            CNG generator = mock(CNG.class);
            doReturn(0.5D, 0D).when(generator).noiseFast2D(-17D, 23D);
            doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
            IrisDimensionCarvingEntry child = fixture.engine.getDimension().getCarvingEntryIndex().get("child-a");
            IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

            assertSame(child, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, -17, -1500, 23, state));
            assertSame(parent, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, -17, -1500, 23, state));
        }
    }

    @Test
    public void cachedColumnResolutionInvalidatesWithDataAndEngineChanges() {
        Fixture fixture = createFixture();
        Fixture replacement = createFixture();
        IrisDimensionCarvingEntry parent = spy(fixture.engine.getDimension().getCarvingEntryIndex().get("root-low"));
        parent.setChildRecursionDepth(1);
        CNG generator = mock(CNG.class);
        doReturn(0.5D).when(generator).noiseFast2D(anyDouble(), anyDouble());
        doReturn(generator).when(parent).getChildrenGenerator(anyLong(), any(PackRuntime.class));
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
        IrisDimensionCarvingEntry firstChild = fixture.engine.getDimension().getCarvingEntryIndex().get("child-a");
        IrisDimensionCarvingEntry replacementChild = replacement.engine.getDimension().getCarvingEntryIndex().get("child-a");

        assertSame(firstChild, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, -17, -1500, 23, state));
        doReturn(replacement.engine.getData()).when(fixture.engine).getData();
        assertSame(firstChild, IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, parent, -17, -1500, 23, state));
        assertSame(replacementChild, IrisDimensionCarvingResolver.resolveFromRoot(replacement.engine, parent, -17, -1500, 23, state));
        assertSame(replacementChild, IrisDimensionCarvingResolver.resolveFromRoot(replacement.engine, parent, -17, -1500, 23, state));

        verify(generator, times(3)).noiseFast2D(-17D, 23D);
    }

    @Test
    public void resolverStatefulOverloadsMatchLegacyResolverAcrossSampleGrid() {
        Fixture fixture = createFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

        for (int worldY = -64; worldY <= 320; worldY += 11) {
            IrisDimensionCarvingEntry legacyRoot = legacyResolveRootEntry(fixture.engine, worldY);
            IrisDimensionCarvingEntry statefulRoot = IrisDimensionCarvingResolver.resolveRootEntry(fixture.engine, worldY, state);
            assertSame("root mismatch at worldY=" + worldY, legacyRoot, statefulRoot);

            for (int worldX = -384; worldX <= 384; worldX += 29) {
                for (int worldZ = -384; worldZ <= 384; worldZ += 31) {
                    IrisDimensionCarvingEntry legacyResolved = legacyResolveFromRoot(fixture.engine, legacyRoot, worldX, worldY, worldZ);
                    IrisDimensionCarvingEntry statefulResolved = IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, statefulRoot, worldX, worldY, worldZ, state);
                    assertSame("entry mismatch at worldY=" + worldY + " worldX=" + worldX + " worldZ=" + worldZ, legacyResolved, statefulResolved);
                    assertSame(legacyResolveEntryBiome(fixture.engine, legacyResolved),
                            IrisDimensionCarvingResolver.resolveBiome(fixture.engine, worldX, worldY, worldZ, state));
                }
            }
            fixture.clearRecordedCalls();
        }
    }

    @Test
    public void resolverStatefulOverloadsMatchLegacyResolverAcrossMixedDepthGraph() {
        Fixture fixture = createMixedDepthFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
        IrisDimensionCarvingResolver.Snapshot lookup = IrisDimensionCarvingResolver.snapshot(fixture.engine);

        for (int worldY = -64; worldY <= 320; worldY += 17) {
            IrisDimensionCarvingEntry legacyRoot = legacyResolveRootEntry(fixture.engine, worldY);
            IrisDimensionCarvingEntry statefulRoot = IrisDimensionCarvingResolver.resolveRootEntry(fixture.engine, worldY, state);
            assertSame("mixed root mismatch at worldY=" + worldY, legacyRoot, statefulRoot);

            for (int worldX = -640; worldX <= 640; worldX += 79) {
                for (int worldZ = -640; worldZ <= 640; worldZ += 83) {
                    IrisDimensionCarvingEntry legacyResolved = legacyResolveFromRoot(fixture.engine, legacyRoot, worldX, worldY, worldZ);
                    IrisDimensionCarvingEntry statefulResolved = IrisDimensionCarvingResolver.resolveFromRoot(fixture.engine, statefulRoot, worldX, worldY, worldZ, state);
                    assertSame("mixed entry mismatch at worldY=" + worldY + " worldX=" + worldX + " worldZ=" + worldZ, legacyResolved, statefulResolved);
                    assertSame(legacyResolveEntryBiome(fixture.engine, legacyResolved),
                            IrisDimensionCarvingResolver.resolveBiome(fixture.engine, worldX, worldY, worldZ, state));
                    assertSame(legacyResolveEntryBiome(fixture.engine, legacyResolved), lookup.resolveBiome(worldX, worldY, worldZ));
                }
            }
            fixture.clearRecordedCalls();
        }
    }

    @Test
    public void caveBiomeStateOverloadMatchesDefaultOverloadAcrossSampleGrid() {
        Fixture fixture = createFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

        for (int y = 1; y <= 300; y += 17) {
            for (int x = -160; x <= 160; x += 23) {
                for (int z = -160; z <= 160; z += 29) {
                    IrisBiome defaultBiome = fixture.engine.getCaveBiome(x, y, z);
                    IrisBiome stateBiome = fixture.engine.getCaveBiome(x, y, z, state);
                    assertSame("cave biome mismatch at x=" + x + " y=" + y + " z=" + z, defaultBiome, stateBiome);
                }
            }
            fixture.clearRecordedCalls();
        }
    }

    @Test
    public void columnAnchoredChunkPlanResolutionIsStableAcrossRepeatedBuilds() {
        Fixture fixture = createMixedDepthFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
        IrisDimensionCarvingEntry root = legacyResolveRootEntry(fixture.engine, 80);

        for (int chunkX = -24; chunkX <= 24; chunkX += 6) {
            for (int chunkZ = -24; chunkZ <= 24; chunkZ += 6) {
                IrisDimensionCarvingEntry[] firstPlan = buildColumnPlan(fixture.engine, root, chunkX, chunkZ, state);
                IrisDimensionCarvingEntry[] secondPlan = buildColumnPlan(fixture.engine, root, chunkX, chunkZ, state);
                for (int columnIndex = 0; columnIndex < firstPlan.length; columnIndex++) {
                    assertSame(
                            "column plan mismatch at chunkX=" + chunkX + " chunkZ=" + chunkZ + " columnIndex=" + columnIndex,
                            firstPlan[columnIndex],
                            secondPlan[columnIndex]
                    );
                }
                fixture.clearRecordedCalls();
            }
        }
    }

    @Test
    public void sharedResolverStateNeverCarriesDimensionEntriesAcrossEngines() {
        Fixture first = createFixture();
        Fixture second = createMixedDepthFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

        IrisDimensionCarvingEntry firstExpected = legacyResolveRootEntry(first.engine, 80);
        IrisDimensionCarvingEntry secondExpected = legacyResolveRootEntry(second.engine, 80);

        assertSame(firstExpected, IrisDimensionCarvingResolver.resolveRootEntry(first.engine, 80, state));
        assertSame(secondExpected, IrisDimensionCarvingResolver.resolveRootEntry(second.engine, 80, state));
        assertSame(firstExpected, IrisDimensionCarvingResolver.resolveRootEntry(first.engine, 80, state));
    }

    @Test
    public void threadLocalResolverNeverCarriesDimensionEntriesAcrossEngines() {
        Fixture first = createFixture();
        Fixture second = createMixedDepthFixture();
        int worldY = 83;

        IrisDimensionCarvingEntry firstExpected = legacyResolveRootEntry(first.engine, worldY);
        IrisDimensionCarvingEntry secondExpected = legacyResolveRootEntry(second.engine, worldY);

        assertSame(firstExpected, IrisDimensionCarvingResolver.resolveRootEntry(first.engine, worldY));
        assertSame(secondExpected, IrisDimensionCarvingResolver.resolveRootEntry(second.engine, worldY));
    }

    @Test
    public void threadLocalResolverInvalidatesWhenTheSameEnginePublishesReplacementData() {
        Fixture first = createFixture();
        Fixture replacement = createMixedDepthFixture();
        AtomicReference<IrisDimension> dimension = new AtomicReference<>(first.engine.getDimension());
        AtomicReference<IrisData> data = new AtomicReference<>(first.engine.getData());
        Engine engine = mock(Engine.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).mockMaker(MockMakers.PROXY));
        doAnswer((InvocationOnMock invocation) -> dimension.get()).when(engine).getDimension();
        doAnswer((InvocationOnMock invocation) -> data.get()).when(engine).getData();

        int worldY = 83;
        IrisDimensionCarvingEntry firstExpected = legacyResolveRootEntry(first.engine, worldY);
        IrisDimensionCarvingEntry replacementExpected = legacyResolveRootEntry(replacement.engine, worldY);
        assertSame(firstExpected, IrisDimensionCarvingResolver.resolveRootEntry(engine, worldY));

        dimension.set(replacement.engine.getDimension());
        data.set(replacement.engine.getData());
        assertSame(replacementExpected, IrisDimensionCarvingResolver.resolveRootEntry(engine, worldY));
    }

    @Test
    public void explicitStateInvalidatesWhenOnlyEngineDataChanges() {
        Fixture fixture = createFixture();
        Engine engine = fixture.engine;
        IrisData firstData = engine.getData();
        IrisData replacementData = MockPackData.create();
        IrisDimensionCarvingEntry entry = mock(IrisDimensionCarvingEntry.class);
        IrisBiome firstBiome = new IrisBiome();
        IrisBiome replacementBiome = new IrisBiome();
        doReturn(firstBiome).when(entry).getRealBiome(firstData);
        doReturn(replacementBiome).when(entry).getRealBiome(replacementData);
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();

        assertSame(firstBiome, IrisDimensionCarvingResolver.resolveEntryBiome(engine, entry, state));
        doReturn(replacementData).when(engine).getData();
        assertSame(replacementBiome, IrisDimensionCarvingResolver.resolveEntryBiome(engine, entry, state));
        doReturn(firstData).when(engine).getData();
        assertSame(firstBiome, IrisDimensionCarvingResolver.resolveEntryBiome(engine, entry, state));
    }

    @Test
    public void biomeResolutionReadsRuntimeBindingOnce() {
        Fixture fixture = createFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
        IrisBiome expected = IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state);
        assertNotNull(expected);
        fixture.clearRecordedCalls();

        assertSame(expected, IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state));
        verify(fixture.engine).getDimension();
        verify(fixture.engine).getData();
    }

    @Test
    public void biomeResolutionInvalidatesAcrossDataDimensionsAndEngines() {
        for (boolean explicitState : new boolean[]{false, true}) {
            IrisDimensionCarvingResolver.State state = explicitState ? new IrisDimensionCarvingResolver.State() : null;
            Fixture fixture = createFixture();
            IrisData firstData = fixture.engine.getData();
            IrisDimension dimension = fixture.engine.getDimension();
            IrisData replacementData = MockPackData.create();
            IrisDimensionCarvingEntry entry = mock(IrisDimensionCarvingEntry.class);
            IrisBiome firstBiome = new IrisBiome();
            IrisBiome replacementBiome = new IrisBiome();
            doReturn(true).when(entry).isEnabled();
            doReturn(firstBiome).when(entry).getRealBiome(firstData);
            doReturn(replacementBiome).when(entry).getRealBiome(replacementData);
            doReturn(new KList<>(entry)).when(dimension).getCarving();

            assertSame(firstBiome, IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state));
            doReturn(replacementData).when(fixture.engine).getData();
            assertSame(replacementBiome, IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state));
            doReturn(firstData).when(fixture.engine).getData();
            assertSame(firstBiome, IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state));

            IrisDimension emptyDimension = new IrisDimension();
            doReturn(emptyDimension).when(fixture.engine).getDimension();
            assertSame(null, IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state));

            Fixture replacement = createMixedDepthFixture();
            IrisDimensionCarvingEntry expectedEntry = legacyResolveFromRoot(replacement.engine,
                    legacyResolveRootEntry(replacement.engine, 83), -17, 83, 23);
            IrisBiome expected = legacyResolveEntryBiome(replacement.engine, expectedEntry);
            assertSame(expected, IrisDimensionCarvingResolver.resolveBiome(replacement.engine, -17, 83, 23, state));
            assertSame(null, IrisDimensionCarvingResolver.resolveBiome(fixture.engine, -17, 83, 23, state));
        }
    }

    @Test
    public void resolverStateUsesWeakRuntimeIdentityBindings() throws NoSuchFieldException {
        Field engineIdentity = IrisDimensionCarvingResolver.State.class.getDeclaredField("engineIdentity");
        Field dimensionIdentity = IrisDimensionCarvingResolver.State.class.getDeclaredField("dimensionIdentity");
        Field dataIdentity = IrisDimensionCarvingResolver.State.class.getDeclaredField("dataIdentity");

        assertSame(WeakReference.class, engineIdentity.getType());
        assertSame(WeakReference.class, dimensionIdentity.getType());
        assertSame(WeakReference.class, dataIdentity.getType());
    }

    @Test(timeout = 20_000L)
    public void longLivedWorkerDoesNotRetainPopulatedResolverStateOrEngine() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch releaseBlocker = new CountDownLatch(1);
        try {
            LifetimeReferences references = executor.submit(this::populateResolverStateLifetimeReferences).get();
            Future<?> blocker = executor.submit(() -> {
                blockerStarted.countDown();
                releaseBlocker.await();
                return null;
            });
            assertTrue(blockerStarted.await(5L, TimeUnit.SECONDS));

            awaitCollection(references);

            releaseBlocker.countDown();
            blocker.get(5L, TimeUnit.SECONDS);
        } finally {
            releaseBlocker.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5L, TimeUnit.SECONDS));
        }
    }

    private LifetimeReferences populateResolverStateLifetimeReferences() throws Exception {
        RetainedFixture fixture = createRetainedFixture();
        assertNotNull(IrisDimensionCarvingResolver.resolveRootEntry(fixture.engine(), 80));

        IrisDimensionCarvingResolver.State populatedState = fixture.engine().getPackRuntime().carvingResolverState();
        Field biomeCacheField = IrisDimensionCarvingResolver.State.class.getDeclaredField("biomeCache");
        biomeCacheField.setAccessible(true);
        assertFalse(((Map<?, ?>) biomeCacheField.get(populatedState)).isEmpty());
        return new LifetimeReferences(
                new WeakReference<>(populatedState),
                new WeakReference<>(fixture.engine()));
    }

    private static void awaitCollection(LifetimeReferences references) {
        AtomicInteger attempt = new AtomicInteger();
        Await.reached("the resolver State and Engine to be collected", Duration.ofSeconds(5L), () -> {
            System.gc();
            if (references.state().get() == null
                    && references.engine().get() == null) {
                return true;
            }
            byte[] pressure = new byte[1_048_576];
            pressure[0] = (byte) attempt.incrementAndGet();
            return false;
        });
        assertTrue("Resolver State was retained", references.state().get() == null);
        assertTrue("Engine was retained", references.engine().get() == null);
    }

    @Test
    public void explicitStateRemainsStronglyCallerOwned() throws Exception {
        RetainedFixture fixture = createRetainedFixture();
        IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
        assertSame(fixture.entry(), IrisDimensionCarvingResolver.resolveRootEntry(
                fixture.engine(), 80, state));

        Field rootsField = IrisDimensionCarvingResolver.State.class.getDeclaredField("roots");
        rootsField.setAccessible(true);
        System.gc();

        assertSame(fixture.entry(), ((IrisDimensionCarvingEntry[]) rootsField.get(state))[80]);
    }

    private RetainedFixture createRetainedFixture() {
        IrisData data = MockPackData.create();
        IrisBiome biome = new IrisBiome();
        biome.setLoader(data);

        @SuppressWarnings("unchecked")
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        doReturn(biome).when(biomeLoader).load("retained");
        doReturn(biomeLoader).when(data).getBiomeLoader();

        IrisDimensionCarvingEntry entry = buildEntry(
                "retained", "retained", new IrisRange(-64, 320), 0, List.of());
        KList<IrisDimensionCarvingEntry> carvingEntries = new KList<>();
        carvingEntries.add(entry);

        IrisDimension dimension = new IrisDimension();
        dimension.setCarving(carvingEntries);

        AtomicReference<PackRuntime> runtime = new AtomicReference<>();
        Engine engine = (Engine) Proxy.newProxyInstance(
                Engine.class.getClassLoader(),
                new Class<?>[]{Engine.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getDimension" -> dimension;
                    case "getData" -> data;
                    case "getPackRuntime" -> runtime.get();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    case "toString" -> "carving-retention-test-engine";
                    default -> throw new UnsupportedOperationException(method.toString());
                });
        runtime.set(PackRuntime.forEngine(engine, data));
        return new RetainedFixture(engine, entry);
    }

    private Fixture createFixture() {
        IrisBiome rootLowBiome = mock(IrisBiome.class);
        IrisBiome rootHighBiome = mock(IrisBiome.class);
        IrisBiome childABiome = mock(IrisBiome.class);
        IrisBiome childBBiome = mock(IrisBiome.class);
        IrisBiome childCBiome = mock(IrisBiome.class);
        IrisBiome fallbackBiome = mock(IrisBiome.class);
        IrisBiome surfaceBiome = mock(IrisBiome.class);

        doReturn(6).when(rootLowBiome).getRarity();
        doReturn(4).when(rootHighBiome).getRarity();
        doReturn(2).when(childABiome).getRarity();
        doReturn(5).when(childBBiome).getRarity();
        doReturn(1).when(childCBiome).getRarity();
        doReturn(0).when(fallbackBiome).getCaveMinDepthBelowSurface();

        @SuppressWarnings("unchecked")
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        doReturn(rootLowBiome).when(biomeLoader).load("root-low");
        doReturn(rootHighBiome).when(biomeLoader).load("root-high");
        doReturn(childABiome).when(biomeLoader).load("child-a");
        doReturn(childBBiome).when(biomeLoader).load("child-b");
        doReturn(childCBiome).when(biomeLoader).load("child-c");

        IrisData data = MockPackData.create();
        doReturn(biomeLoader).when(data).getBiomeLoader();

        IrisDimensionCarvingEntry rootLow = buildEntry("root-low", "root-low", new IrisRange(-64, 120), 4, List.of("child-a", "child-b"));
        IrisDimensionCarvingEntry rootHigh = buildEntry("root-high", "root-high", new IrisRange(121, 320), 3, List.of("child-b", "child-c"));
        IrisDimensionCarvingEntry childA = buildEntry("child-a", "child-a", new IrisRange(-2048, -1024), 3, List.of("child-b"));
        IrisDimensionCarvingEntry childB = buildEntry("child-b", "child-b", new IrisRange(-2048, -1024), 2, List.of("child-c", "child-a"));
        IrisDimensionCarvingEntry childC = buildEntry("child-c", "child-c", new IrisRange(-2048, -1024), 1, List.of());

        KList<IrisDimensionCarvingEntry> carvingEntries = new KList<>();
        carvingEntries.add(rootLow);
        carvingEntries.add(rootHigh);
        carvingEntries.add(childA);
        carvingEntries.add(childB);
        carvingEntries.add(childC);

        Map<String, IrisDimensionCarvingEntry> index = new HashMap<>();
        index.put(rootLow.getId(), rootLow);
        index.put(rootHigh.getId(), rootHigh);
        index.put(childA.getId(), childA);
        index.put(childB.getId(), childB);
        index.put(childC.getId(), childC);

        IrisDimension dimension = mock(IrisDimension.class);
        doReturn(carvingEntries).when(dimension).getCarving();
        doReturn(index).when(dimension).getCarvingEntryIndex();

        Engine engine = mock(Engine.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).mockMaker(MockMakers.PROXY));
        doReturn(dimension).when(engine).getDimension();
        doReturn(data).when(engine).getData();
        doReturn(new SeedManager(913_531_771L)).when(engine).getSeedManager();
        doReturn(IrisWorld.builder().minHeight(-64).maxHeight(320).build()).when(engine).getWorld();
        doReturn(surfaceBiome).when(engine).getSurfaceBiome(anyInt(), anyInt());
        doReturn(fallbackBiome).when(engine).getCaveBiome(anyInt(), anyInt());

        return new Fixture(engine, new Object[]{engine, dimension, data, biomeLoader,
                rootLowBiome, rootHighBiome, childABiome, childBBiome, childCBiome,
                fallbackBiome, surfaceBiome});
    }

    private Fixture createMixedDepthFixture() {
        IrisBiome rootLowBiome = mock(IrisBiome.class);
        IrisBiome rootHighBiome = mock(IrisBiome.class);
        IrisBiome childABiome = mock(IrisBiome.class);
        IrisBiome childBBiome = mock(IrisBiome.class);
        IrisBiome childCBiome = mock(IrisBiome.class);
        IrisBiome childDBiome = mock(IrisBiome.class);
        IrisBiome childEBiome = mock(IrisBiome.class);
        IrisBiome childFBiome = mock(IrisBiome.class);
        IrisBiome childGBiome = mock(IrisBiome.class);
        IrisBiome fallbackBiome = mock(IrisBiome.class);
        IrisBiome surfaceBiome = mock(IrisBiome.class);

        doReturn(7).when(rootLowBiome).getRarity();
        doReturn(5).when(rootHighBiome).getRarity();
        doReturn(2).when(childABiome).getRarity();
        doReturn(3).when(childBBiome).getRarity();
        doReturn(6).when(childCBiome).getRarity();
        doReturn(1).when(childDBiome).getRarity();
        doReturn(4).when(childEBiome).getRarity();
        doReturn(8).when(childFBiome).getRarity();
        doReturn(2).when(childGBiome).getRarity();
        doReturn(0).when(fallbackBiome).getCaveMinDepthBelowSurface();

        @SuppressWarnings("unchecked")
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        doReturn(rootLowBiome).when(biomeLoader).load("root-low");
        doReturn(rootHighBiome).when(biomeLoader).load("root-high");
        doReturn(childABiome).when(biomeLoader).load("child-a");
        doReturn(childBBiome).when(biomeLoader).load("child-b");
        doReturn(childCBiome).when(biomeLoader).load("child-c");
        doReturn(childDBiome).when(biomeLoader).load("child-d");
        doReturn(childEBiome).when(biomeLoader).load("child-e");
        doReturn(childFBiome).when(biomeLoader).load("child-f");
        doReturn(childGBiome).when(biomeLoader).load("child-g");

        IrisData data = MockPackData.create();
        doReturn(biomeLoader).when(data).getBiomeLoader();

        IrisDimensionCarvingEntry rootLow = buildEntry("root-low", "root-low", new IrisRange(-64, 120), 7, List.of("child-a", "child-d", "child-e"));
        IrisDimensionCarvingEntry rootHigh = buildEntry("root-high", "root-high", new IrisRange(121, 320), 6, List.of("child-b", "child-c", "child-f"));
        IrisDimensionCarvingEntry childA = buildEntry("child-a", "child-a", new IrisRange(-4096, 4096), 5, List.of("child-b", "child-g"));
        IrisDimensionCarvingEntry childB = buildEntry("child-b", "child-b", new IrisRange(-4096, 4096), 1, List.of("child-c"));
        IrisDimensionCarvingEntry childC = buildEntry("child-c", "child-c", new IrisRange(-4096, 4096), 0, List.of());
        IrisDimensionCarvingEntry childD = buildEntry("child-d", "child-d", new IrisRange(-4096, 4096), 6, List.of("child-e", "child-f"));
        IrisDimensionCarvingEntry childE = buildEntry("child-e", "child-e", new IrisRange(-4096, 4096), 2, List.of("child-a"));
        IrisDimensionCarvingEntry childF = buildEntry("child-f", "child-f", new IrisRange(-4096, 4096), 8, List.of("child-g", "child-c"));
        IrisDimensionCarvingEntry childG = buildEntry("child-g", "child-g", new IrisRange(-4096, 4096), 3, List.of("child-d"));

        KList<IrisDimensionCarvingEntry> carvingEntries = new KList<>();
        carvingEntries.add(rootLow);
        carvingEntries.add(rootHigh);
        carvingEntries.add(childA);
        carvingEntries.add(childB);
        carvingEntries.add(childC);
        carvingEntries.add(childD);
        carvingEntries.add(childE);
        carvingEntries.add(childF);
        carvingEntries.add(childG);

        Map<String, IrisDimensionCarvingEntry> index = new HashMap<>();
        index.put(rootLow.getId(), rootLow);
        index.put(rootHigh.getId(), rootHigh);
        index.put(childA.getId(), childA);
        index.put(childB.getId(), childB);
        index.put(childC.getId(), childC);
        index.put(childD.getId(), childD);
        index.put(childE.getId(), childE);
        index.put(childF.getId(), childF);
        index.put(childG.getId(), childG);

        IrisDimension dimension = mock(IrisDimension.class);
        doReturn(carvingEntries).when(dimension).getCarving();
        doReturn(index).when(dimension).getCarvingEntryIndex();

        Engine engine = mock(Engine.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).mockMaker(MockMakers.PROXY));
        doReturn(dimension).when(engine).getDimension();
        doReturn(data).when(engine).getData();
        doReturn(new SeedManager(4_627_991_643L)).when(engine).getSeedManager();
        doReturn(IrisWorld.builder().minHeight(-64).maxHeight(320).build()).when(engine).getWorld();
        doReturn(surfaceBiome).when(engine).getSurfaceBiome(anyInt(), anyInt());
        doReturn(fallbackBiome).when(engine).getCaveBiome(anyInt(), anyInt());

        return new Fixture(engine, new Object[]{engine, dimension, data, biomeLoader,
                rootLowBiome, rootHighBiome, childABiome, childBBiome, childCBiome,
                childDBiome, childEBiome, childFBiome, childGBiome, fallbackBiome, surfaceBiome});
    }

    private IrisDimensionCarvingEntry[] buildColumnPlan(Engine engine, IrisDimensionCarvingEntry rootEntry, int chunkX, int chunkZ, IrisDimensionCarvingResolver.State state) {
        IrisDimensionCarvingEntry[] plan = new IrisDimensionCarvingEntry[256];
        for (int localX = 0; localX < 16; localX++) {
            int worldX = (chunkX << 4) + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int worldZ = (chunkZ << 4) + localZ;
                int columnIndex = (localX << 4) | localZ;
                plan[columnIndex] = IrisDimensionCarvingResolver.resolveFromRoot(engine, rootEntry, worldX, 40, worldZ, state);
            }
        }
        return plan;
    }

    private IrisDimensionCarvingEntry buildEntry(String id, String biome, IrisRange worldRange, int depth, List<String> children) {
        IrisDimensionCarvingEntry entry = new IrisDimensionCarvingEntry();
        entry.setId(id);
        entry.setEnabled(true);
        entry.setBiome(biome);
        entry.setWorldYRange(worldRange);
        entry.setChildRecursionDepth(depth);
        entry.setChildren(new KList<>(children));
        return entry;
    }

    private IrisDimensionCarvingEntry legacyResolveRootEntry(Engine engine, int worldY) {
        IrisDimension dimension = engine.getDimension();
        List<IrisDimensionCarvingEntry> entries = dimension.getCarving();
        if (entries == null || entries.isEmpty()) {
            return null;
        }

        IrisDimensionCarvingEntry resolved = null;
        for (IrisDimensionCarvingEntry entry : entries) {
            if (!legacyIsRootCandidate(engine, entry, worldY)) {
                continue;
            }

            resolved = entry;
        }

        return resolved;
    }

    private IrisDimensionCarvingEntry legacyResolveFromRoot(Engine engine, IrisDimensionCarvingEntry rootEntry, int worldX, int worldY, int worldZ) {
        if (rootEntry == null) {
            return null;
        }

        IrisBiome rootBiome = legacyResolveEntryBiome(engine, rootEntry);
        if (rootBiome == null) {
            return null;
        }

        int remainingDepth = clampDepth(rootEntry.getChildRecursionDepth());
        if (remainingDepth <= 0) {
            return rootEntry;
        }

        Map<String, IrisDimensionCarvingEntry> entryIndex = engine.getDimension().getCarvingEntryIndex();
        IrisDimensionCarvingEntry current = rootEntry;
        int depth = remainingDepth;
        while (depth > 0) {
            IrisDimensionCarvingEntry selected = legacySelectChild(engine, current, worldX, worldZ, entryIndex);
            if (selected == null || selected == current || selected.getWorldYRange() != null
                    && !selected.getWorldYRange().contains(worldY)) {
                break;
            }

            depth--;
            int childDepthLimit = clampDepth(selected.getChildRecursionDepth());
            if (childDepthLimit < depth) {
                depth = childDepthLimit;
            }
            current = selected;
        }

        return current;
    }

    private IrisBiome legacyResolveEntryBiome(Engine engine, IrisDimensionCarvingEntry entry) {
        if (entry == null) {
            return null;
        }

        return entry.getRealBiome(engine.getData());
    }

    private boolean legacyIsRootCandidate(Engine engine, IrisDimensionCarvingEntry entry, int worldY) {
        if (entry == null || !entry.isEnabled()) {
            return false;
        }

        IrisRange worldYRange = entry.getWorldYRange();
        if (worldYRange != null && !worldYRange.contains(worldY)) {
            return false;
        }

        return legacyResolveEntryBiome(engine, entry) != null;
    }

    private IrisDimensionCarvingEntry legacySelectChild(
            Engine engine,
            IrisDimensionCarvingEntry parent,
            int worldX,
            int worldZ,
            Map<String, IrisDimensionCarvingEntry> entryIndex
    ) {
        KList<String> children = parent.getChildren();
        if (children == null || children.isEmpty()) {
            return parent;
        }

        IrisBiome parentBiome = legacyResolveEntryBiome(engine, parent);
        if (parentBiome == null) {
            return parent;
        }

        KList<LegacyCarvingChoice> options = new KList<>();
        for (String childId : children) {
            if (childId == null || childId.isBlank()) {
                continue;
            }

            IrisDimensionCarvingEntry child = entryIndex.get(childId.trim());
            if (child == null || !child.isEnabled()) {
                continue;
            }

            IrisBiome childBiome = legacyResolveEntryBiome(engine, child);
            if (childBiome == null) {
                continue;
            }

            options.add(new LegacyCarvingChoice(child, rarity(childBiome)));
        }

        options.add(new LegacyCarvingChoice(parent, rarity(parentBiome)));
        if (options.size() <= 1) {
            return parent;
        }

        long seed = engine.getSeedManager().getCarve() ^ CHILD_SEED_SALT;
        CNG childGenerator = parent.getChildrenGenerator(seed, PackRuntime.of(engine));
        LegacyCarvingChoice selected = childGenerator.fitRarity(options, worldX, worldZ);
        if (selected == null || selected.entry == null) {
            return parent;
        }

        return selected.entry;
    }

    private int rarity(IrisBiome biome) {
        if (biome == null) {
            return 1;
        }

        int rarity = biome.getRarity();
        return Math.max(rarity, 1);
    }

    private int clampDepth(int depth) {
        if (depth <= 0) {
            return 0;
        }

        return Math.min(depth, MAX_CHILD_DEPTH);
    }

    private record Fixture(Engine engine, Object[] mocks) {
        private void clearRecordedCalls() {
            clearInvocations(mocks);
        }
    }

    private record RetainedFixture(Engine engine, IrisDimensionCarvingEntry entry) {
    }

    private record LifetimeReferences(
            WeakReference<IrisDimensionCarvingResolver.State> state,
            WeakReference<Engine> engine
    ) {
    }

    private static final class LegacyCarvingChoice implements Rarity {
        private final IrisDimensionCarvingEntry entry;
        private final int rarity;

        private LegacyCarvingChoice(IrisDimensionCarvingEntry entry, int rarity) {
            this.entry = entry;
            this.rarity = rarity;
        }

        @Override
        public int getRarity() {
            return rarity;
        }
    }
}
