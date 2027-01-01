package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.stream.ProvisionalAnswerException;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.CaveWorks;
import art.arcane.iris.structure.layout.IrisDungeonLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructureAnchorMode;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.StructureDistribution;
import art.arcane.iris.structure.placement.StructurePlacementGrid;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleFunction;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class StructureStartReachTest {
    private static final long SEED = 1337L;
    private static final int CARVE_BLOCKS = 1;
    private static final int OBJECT_SOURCE_BLOCKS = 40;
    private static final int FLOATING_BLOCKS = 48;
    private static final StructureStartReach.Footprints POSSIBLE =
            (placement, chunkX, chunkZ, possible) -> StructureStartReach.Footprint.of(possible);
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, -1}, {-1, 1}};

    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    @Test
    public void aStartWithoutAKnownSiteReachesAsFarAsItsStructureMay() {
        for (int cell : new int[]{-3, 0, 2}) {
            IrisStructurePlacement town = town("town", 64);
            int[] start = start(town, cell, -cell);
            IrisStructureComponent component = component(engine(town), town, 6);
            for (int[] side : SIDES) {
                assertTrue(isTouched(component, start[0] + side[0] * 6, start[1] + side[1] * 6));
                assertFalse(isTouched(component, start[0] + side[0] * 7, start[1] + side[1] * 7));
                assertTrue(isTouched(component, start[0] + side[0] * 2, start[1] + side[1] * 2));
            }
            assertTrue(isTouched(component, start[0], start[1]));
        }
    }

    @Test
    public void settledBoundsAreSharedByNeighbouringChunks() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = ChunkArea.around(start[0], start[1], 2);
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        StructureStartReach reach = reach(engine(town), town, (placement, x, z, possible) -> () -> {
            reads.incrementAndGet();
            return site;
        });
        reach.lowestTouching(start[0], start[1]);
        int settled = reads.get();
        assertTrue(settled > 0);
        reach.lowestTouching(start[0], start[1]);
        assertEquals(settled, reads.get());
    }

    @Test
    public void aStartTellsHowFarDownItBuildsWhereItCouldTouch() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = ChunkArea.around(start[0], start[1], 2);
        StructureStartReach planned = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> new StructureStartReach.Footprint() {
            @Override
            public ChunkArea widest() {
                return site;
            }

            @Override
            public int lowestY() {
                return 61;
            }
        });
        assertEquals(61, planned.lowestTouching(start[0] + 2, start[1]));
        assertEquals(Integer.MAX_VALUE, planned.lowestTouching(start[0] + 3, start[1]));

        StructureStartReach unknown = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> StructureStartReach.Footprint.of(site));
        assertEquals(Integer.MIN_VALUE, unknown.lowestTouching(start[0] + 2, start[1]));
    }

    @Test
    public void aSiteTouchesItsOwnGroundWhereverItMovedAndNothingElse() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = new ChunkArea(start[0] + 2, start[1] - 4, start[0] + 5, start[1] - 1);
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> StructureStartReach.Footprint.of(site));

        for (int x = start[0] - 8; x <= start[0] + 8; x++) {
            for (int z = start[1] - 8; z <= start[1] + 8; z++) {
                assertEquals(x + "," + z, site.contains(x, z), isTouched(reach, x, z));
            }
        }
    }

    @Test
    public void aStartThatFindsNoRoomTouchesNothing() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        AtomicInteger asked = new AtomicInteger();
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> {
            asked.incrementAndGet();
            return null;
        });

        assertEquals(List.of(), reach.building(start[0], start[1]));
        assertFalse(isTouched(reach, start[0] + 1, start[1]));
        assertEquals(1, asked.get());
    }

    @Test
    public void anAnswerThatIsNotFinalNeverShrinksTheReach() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = ChunkArea.around(start[0], start[1], 1);
        List<StructureStartReach.Footprints> unsure = List.of((placement, chunkX, chunkZ, farthest) -> {
            ProvisionalSampling.mark();
            return null;
        }, (placement, chunkX, chunkZ, farthest) -> {
            ProvisionalSampling.mark();
            return StructureStartReach.Footprint.of(site);
        }, (placement, chunkX, chunkZ, farthest) -> {
            throw new ProvisionalAnswerException("not final");
        });
        for (StructureStartReach.Footprints guess : unsure) {
            AtomicReference<StructureStartReach.Footprints> answer = new AtomicReference<>(guess);
            StructureStartReach reach = reach(engine(town), town,
                    (placement, chunkX, chunkZ, farthest) -> answer.get().of(placement, chunkX, chunkZ, farthest));

            assertTrue(isTouched(reach, start[0] + 6, start[1]));
            answer.set((placement, chunkX, chunkZ, farthest) -> StructureStartReach.Footprint.of(site));
            assertFalse(isTouched(reach, start[0] + 6, start[1]));
            assertTrue(isTouched(reach, start[0] + 1, start[1]));
        }
    }

    @Test
    public void aStartReachesTheTreesItsPiecesMayClear() {
        IrisStructurePlacement hut = town("hut", 64);
        IrisStructurePlacement fortress = elsewhere("fortress");
        int[] start = start(hut, 1, -1);
        IrisStructureComponent component = component(engine(hut, fortress), Map.of("hut", structure(2), "fortress", structure(8)),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20), ReservedFlag.FLOATING_OBJECT, pass(ReservedFlag.FLOATING_OBJECT, 9)));

        assertTrue(isTouched(component, start[0] + 5, start[1]));
        assertFalse(isTouched(component, start[0] + 6, start[1]));
    }

    @Test
    public void theLargestStructureReachesTheTreesItMayClearToo() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        IrisStructureComponent component = component(engine(town), Map.of("town", structure(6)),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20)));

        assertTrue(isTouched(component, start[0] - 9, start[1]));
        assertFalse(isTouched(component, start[0] - 10, start[1]));
    }

    @Test
    public void aDungeonReachesTheEndOfTheWayIntoACave() {
        IrisStructurePlacement dungeon = town("dungeon", 64);
        int[] start = start(dungeon, 0, 0);
        IrisStructure buried = structure(2).setLayout(new IrisStructureLayout().setDungeon(new IrisDungeonLayout()));
        IrisStructureComponent component = component(engine(dungeon), Map.of("dungeon", buried), Map.of());
        int farthest = 2 + Math.ceilDiv(CaveWorks.WAY_REACH, 16);

        assertTrue(isTouched(component, start[0] + farthest, start[1]));
        assertFalse(isTouched(component, start[0] + farthest + 1, start[1]));
    }

    @Test(timeout = 60_000L)
    public void theStructureFilesAreReadSideBySide() {
        IrisStructurePlacement hut = town("hut", 64);
        IrisStructurePlacement fortress = elsewhere("fortress");
        CountDownLatch reading = new CountDownLatch(2);
        IrisStructureComponent component = component(engine(hut, fortress), (String key) -> {
            reading.countDown();
            try {
                assertTrue("the other file waits for this one", reading.await(30, TimeUnit.SECONDS));
            } catch (InterruptedException interruption) {
                throw new IllegalStateException(interruption);
            }
            return structure(key.equals("hut") ? 2 : 8);
        }, Map.of());

        assertEquals("none of them opens into a cave", 0, component.getInputRadius());
    }

    @Test
    public void aBuriedLayoutReachesTheTreesItsGroundWorksClear() {
        IrisStructurePlacement vault = town("vault", 64).setAnchor(IrisStructureAnchorMode.HEIGHT_BAND);
        int[] start = start(vault, 0, 0);
        IrisStructureComponent component = component(engine(vault),
                Map.of("vault", structure(2).setLayout(new IrisStructureLayout())),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20)));

        assertTrue(isTouched(component, start[0] + 5, start[1]));
        assertFalse(isTouched(component, start[0] + 6, start[1]));
    }

    @Test
    public void whatIsPlannedAheadIsKnownWhenTheChunksAsk() {
        IrisStructurePlacement town = town("town", 64);
        int[] near = start(town, 0, 0);
        int[] far = start(town, 3, 0);
        List<String> looked = new ArrayList<>();
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> {
            looked.add(chunkX + "," + chunkZ);
            return StructureStartReach.Footprint.of(ChunkArea.around(chunkX, chunkZ, 1));
        });
        ChunkArea ahead = ChunkArea.around(near[0], near[1], 1);
        List<Runnable> unknown = new ArrayList<>();

        reach.plan(ahead, unknown::add);
        assertEquals(List.of(), looked);
        unknown.forEach(Runnable::run);
        assertEquals(List.of(near[0] + "," + near[1]), looked);
        assertTrue(isTouched(reach, near[0] + 1, near[1]));
        assertEquals(1, looked.size());

        List<Runnable> again = new ArrayList<>();
        reach.plan(ahead, again::add);
        assertEquals(List.of(), again);
        assertTrue(isTouched(reach, far[0], far[1]));
        assertEquals(2, looked.size());
    }

    @Test
    public void overlappingPlacementsTouchWhatAnyOfThemCovers() {
        IrisStructurePlacement town = town("town", 48);
        IrisStructurePlacement hut = town("hut", 5);
        StructureStartReach reach = new StructureStartReach(engine(town, hut), 0, List.of(town, hut),
                (IrisStructurePlacement placement) -> placement == town ? 6 * 16 + 1 : 16, POSSIBLE);

        for (int x = -60; x <= 60; x++) {
            for (int z = -60; z <= 60; z++) {
                assertEquals(x + "," + z, isCovered(town, 7, x, z) || isCovered(hut, 1, x, z), isTouched(reach, x, z));
            }
        }
    }

    @Test(timeout = 60_000L)
    public void theStartsNearAChunkAreLookedAtSideBySide() {
        IrisStructurePlacement town = town("town", 30);
        int[] one = start(town, 0, 0);
        int[] other = start(town, 1, 0);
        CountDownLatch looking = new CountDownLatch(2);
        StructureStartReach reach = new StructureStartReach(engine(town), 0, List.of(town),
                (IrisStructurePlacement ignored) -> 40 * 16, (placement, chunkX, chunkZ, possible) -> {
            looking.countDown();
            try {
                assertTrue("the other start waits for this one", looking.await(30, TimeUnit.SECONDS));
            } catch (InterruptedException interruption) {
                throw new IllegalStateException(interruption);
            }
            return StructureStartReach.Footprint.of(ChunkArea.around(chunkX, chunkZ, 1));
        });

        assertEquals(List.of(town), placements(reach.building(one[0], one[1])));
        assertEquals(List.of(town), placements(reach.building(other[0], other[1])));
    }

    @Test(timeout = 60_000L)
    public void aThreadGoesOnToTheNextStartWhileAnotherIsAtTheFirst() throws InterruptedException {
        IrisStructurePlacement town = town("town", 30);
        ChunkArea everywhere = ChunkArea.around(start(town, 0, 0)[0], start(town, 0, 0)[1], 1).union(ChunkArea.around(start(town, 1, 0)[0], start(town, 1, 0)[1], 1));
        CountDownLatch atTheFirst = new CountDownLatch(1);
        CountDownLatch othersDone = new CountDownLatch(1);
        List<String> looked = Collections.synchronizedList(new ArrayList<>());
        StructureStartReach reach = new StructureStartReach(engine(town), 0, List.of(town), (IrisStructurePlacement ignored) -> 40 * 16, (placement, chunkX, chunkZ, possible) -> {
            looked.add(chunkX + "," + chunkZ);
            if (atTheFirst.getCount() > 0) {
                atTheFirst.countDown();
                try {
                    assertTrue(othersDone.await(30, TimeUnit.SECONDS));
                } catch (InterruptedException interruption) {
                    throw new IllegalStateException(interruption);
                }
            }
            return StructureStartReach.Footprint.of(possible);
        });
        List<Runnable> one = new ArrayList<>();
        reach.plan(everywhere, one::add);
        List<Runnable> other = new ArrayList<>();
        reach.plan(everywhere, other::add);
        assertTrue(one.size() > 1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread first = new Thread(() -> one.getFirst().run());
        first.setUncaughtExceptionHandler((Thread ignored, Throwable thrown) -> failure.set(thrown));
        first.start();
        assertTrue(atTheFirst.await(30, TimeUnit.SECONDS));

        List<Runnable> during = new ArrayList<>();
        reach.plan(everywhere, during::add);
        assertEquals("omit only the claimed start", one.size() - 1, during.size());
        other.forEach(Runnable::run);
        assertEquals(other.size(), looked.size());
        othersDone.countDown();
        first.join();
        assertEquals(null, failure.get());
        List<Runnable> left = new ArrayList<>();
        reach.plan(everywhere, left::add);
        assertEquals("known once the first thread is done", List.of(), left);
        assertEquals(Set.copyOf(looked).size(), looked.size());
    }

    @Test
    public void aStartItsBiomeDoesNotPlaceReachesNothing() {
        IrisStructurePlacement town = town("town", 64);
        int[] placed = start(town, 0, 0);
        int[] skipped = start(town, -1, 0);
        IrisBiome plains = new IrisBiome();
        plains.setStructures(new KList<>(town));
        IrisBiome desert = new IrisBiome();
        Engine engine = engine();
        when(engine.getAllBiomes()).thenReturn(new KList<>(plains, desert));
        ProceduralStream<IrisBiome> biomes = biomeStream((double x) -> x >= 0 ? plains : desert);
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.getTrueBiomeStream()).thenReturn(biomes);
        when(complex.possibleTrueBiomes(anyInt(), anyInt())).thenAnswer(call -> new KList<>(biomes.get(call.<Integer>getArgument(0), call.<Integer>getArgument(1))));
        when(engine.getComplex()).thenReturn(complex);
        StructureStartReach reach = reach(engine, town, POSSIBLE);

        assertTrue(isTouched(reach, placed[0] + 4, placed[1]));
        assertFalse(isTouched(reach, skipped[0] + 4, skipped[1]));
        assertEquals(List.of(), reach.building(skipped[0], skipped[1]));
    }

    @Test
    public void biomesAreLookedUpOnlyWhereAStartCouldCoverTheChunk() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        Engine engine = engine(town);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getComplex()).thenReturn(complex);
        StructureStartReach reach = reach(engine, town, POSSIBLE);

        isTouched(reach, start[0] + 7, start[1]);
        verifyNoInteractions(complex);
        isTouched(reach, start[0] + 6, start[1]);
        assertFalse(mockingDetails(complex).getInvocations().isEmpty());
        clearInvocations(complex);
        isTouched(reach, start[0] - 6, start[1]);
        verifyNoInteractions(complex);
    }

    @Test
    public void aNewPackRevisionDropsTheOldStarts() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        Engine engine = engine(town);
        AtomicInteger revision = new AtomicInteger();
        when(engine.getCacheID()).thenAnswer(call -> revision.get());
        IrisStructureComponent component = component(engine, town, 6);

        assertTrue(isTouched(component, start[0] + 6, start[1]));
        engine.getDimension().setStructures(new KList<>());
        revision.incrementAndGet();
        assertFalse(isTouched(component, start[0] + 6, start[1]));
    }

    @Test
    public void everyChunkOfTwoStructuresWritesThemInTheSameOrder() {
        IrisStructurePlacement town = town("town", 64);
        IrisStructurePlacement hut = town("hut", 64);
        int[] first = start(town, 0, 0);
        int[] other = start(hut, 0, 0);
        StructureStartReach reach = new StructureStartReach(engine(town, hut), 0, List.of(town, hut), (IrisStructurePlacement ignored) -> 64 * 16,
                (placement, chunkX, chunkZ, possible) -> {
                    int[] own = placement == town ? first : other;
                    return chunkX == own[0] && chunkZ == own[1] ? StructureStartReach.Footprint.of(ChunkArea.around(first[0], first[1], placement == town ? 2 : 1)) : null;
                });

        List<StructureStart> both = reach.building(first[0], first[1]);
        assertEquals(2, both.size());
        for (int[] side : SIDES) {
            assertEquals(both, reach.building(first[0] + side[0], first[1] + side[1]));
            assertEquals(List.of(town), placements(reach.building(first[0] + 2 * side[0], first[1] + 2 * side[1])));
            assertEquals(List.of(), reach.building(first[0] + 3 * side[0], first[1] + 3 * side[1]));
        }
    }

    @Test
    public void aStructureHasBlocksWhereItIsBuiltNotWhereItClearsTrees() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea built = ChunkArea.around(start[0], start[1], 1);
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> new StructureStartReach.Footprint() {
            @Override
            public ChunkArea widest() {
                return ChunkArea.around(chunkX, chunkZ, 4);
            }

            @Override
            public ChunkArea blocks() {
                return built;
            }
        });

        for (int x = start[0] - 5; x <= start[0] + 5; x++) {
            assertEquals(built.contains(x, start[1]) ? List.of(town) : List.of(), placements(reach.building(x, start[1])));
        }
        assertTrue(isTouched(reach, start[0] + 3, start[1]));
    }

    @Test
    public void aStartThatIsNotFinalIsStillAskedForItsBlocks() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        AtomicBoolean unsure = new AtomicBoolean(true);
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> {
            if (unsure.get()) {
                ProvisionalSampling.mark();
            }
            return StructureStartReach.Footprint.of(ChunkArea.around(chunkX, chunkZ, 1));
        });

        assertEquals(List.of(town), placements(reach.building(start[0] + 6, start[1])));
        unsure.set(false);
        assertEquals(List.of(), reach.building(start[0] + 6, start[1]));
        assertEquals(List.of(town), placements(reach.building(start[0] + 1, start[1])));
    }

    /** A structure asks for nothing but the chunk that is generated, wherever it starts and however large it is. */
    @Test
    public void aChunkOfAStructureRunsThePassesOfAWorldWithoutIt() {
        IrisStructurePlacement town = town("town", 64);
        for (int cell : new int[]{-2, 1}) {
            int[] start = start(town, cell, cell);
            for (int distance : new int[]{0, 1, 6, 7}) {
                int x = start[0] + distance;
                int z = start[1] - distance;
                Passes without = generate(engine(), component(engine(), null, 0), x, z);
                Engine engine = engine(town);
                Passes with = generate(engine, component(engine, town, 6), x, z);

                assertEquals(without.carving.visited, with.carving.visited);
                assertEquals(without.objects.visited, with.objects.visited);
                assertEquals(without.floating.visited, with.floating.visited);
                assertEquals(Set.of(x + "," + z), with.structures.visited);
                assertTrue(with.order.indexOf("structures") > with.order.lastIndexOf("floating"));
            }
        }
    }

    @Test
    public void aDungeonReadsTheCavesItMayOpenInto() {
        IrisStructurePlacement town = town("town", 64);
        IrisStructurePlacement dungeon = town("dungeon", 64);
        IrisStructure buried = structure(6).setLayout(new IrisStructureLayout().setDungeon(new IrisDungeonLayout()));
        IrisStructureComponent component = component(engine(town, dungeon), Map.of("town", structure(6), "dungeon", buried), Map.of());

        assertEquals(0, component.getOutputRadius());
        assertEquals(CaveWorks.REACH, component.getInputRadius());
        assertEquals("only where one is near", 0, component.getEagerInputRadius(component.getInputRadius()));
        assertEquals(0, component(engine(town), town, 6).getInputRadius());
    }

    private static List<IrisStructurePlacement> placements(List<StructureStart> starts) {
        return starts.stream().map(StructureStart::placement).toList();
    }

    private static boolean isTouched(IrisStructureComponent component, int chunkX, int chunkZ) {
        return component.lowestTouching(chunkX, chunkZ) != Integer.MAX_VALUE;
    }

    private static boolean isTouched(StructureStartReach reach, int chunkX, int chunkZ) {
        return reach.lowestTouching(chunkX, chunkZ) != Integer.MAX_VALUE;
    }

    private static StructureStartReach reach(Engine engine, IrisStructurePlacement placement, StructureStartReach.Footprints footprints) {
        return new StructureStartReach(engine, 0, List.of(placement), (IrisStructurePlacement ignored) -> 6 * 16, footprints);
    }

    private static boolean isCovered(IrisStructurePlacement placement, int chunks, int chunkX, int chunkZ) {
        for (int x = chunkX - chunks; x <= chunkX + chunks; x++) {
            for (int z = chunkZ - chunks; z <= chunkZ + chunks; z++) {
                if (StructurePlacementGrid.startsInChunk(placement, x, z, SEED)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** One start in every cell: a separation this wide leaves no other spot. */
    private static IrisStructurePlacement town(String key, int spacing) {
        IrisStructurePlacement placement = new IrisStructurePlacement()
                .setDistribution(StructureDistribution.RANDOM_SPREAD).setSpacing(spacing).setSeparation(spacing - 1)
                .setUnderwater(true);
        placement.setStructures(new KList<>(key));
        return placement;
    }

    private static IrisStructurePlacement elsewhere(String key) {
        IrisStructurePlacement placement = new IrisStructurePlacement().setDistribution(StructureDistribution.DENSITY).setDensity(0D);
        placement.setStructures(new KList<>(key));
        return placement;
    }

    private static int[] start(IrisStructurePlacement placement, int cellX, int cellZ) {
        int[][] found = new int[1][];
        int spacing = placement.getSpacing();
        StructurePlacementGrid.forEachStart(placement, cellX * spacing, cellZ * spacing,
                (cellX + 1) * spacing - 1, (cellZ + 1) * spacing - 1, SEED, (int x, int z) -> found[0] = new int[]{x, z});
        return found[0];
    }

    private static Engine engine(IrisStructurePlacement... placements) {
        Engine engine = mock(Engine.class);
        SeedManager seeds = mock(SeedManager.class);
        when(seeds.getMantle()).thenReturn(SEED);
        when(engine.getSeedManager()).thenReturn(seeds);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);
        IrisDimension dimension = new IrisDimension();
        dimension.setStructures(new KList<>(placements));
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getAllBiomes()).thenReturn(new KList<>());
        return engine;
    }

    @SuppressWarnings("unchecked")
    private static ProceduralStream<IrisBiome> biomeStream(DoubleFunction<IrisBiome> biomeAt) {
        ProceduralStream<IrisBiome> stream = mock(ProceduralStream.class);
        when(stream.get(anyDouble(), anyDouble())).thenAnswer(call -> biomeAt.apply(call.getArgument(0)));
        return stream;
    }

    private static RecordingStructures component(Engine engine, IrisStructurePlacement placement, int maxSizeChunks) {
        return component(engine, placement == null ? Map.of()
                : Map.of(placement.getStructures().getFirst(), structure(maxSizeChunks)), Map.of());
    }

    private static RecordingStructures component(Engine engine, Map<String, IrisStructure> structures,
                                                 Map<MantleFlag, MantleComponent> passes) {
        return component(engine, structures::get, passes);
    }

    private static RecordingStructures component(Engine engine, Function<String, IrisStructure> structures,
                                                 Map<MantleFlag, MantleComponent> passes) {
        EngineMantle engineMantle = mock(EngineMantle.class);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getRegisteredComponents()).thenReturn(passes);
        IrisData data = mock(IrisData.class);
        when(engineMantle.getData()).thenReturn(data);
        when(data.load(eq(IrisStructure.class), anyString(), eq(false))).thenAnswer(call -> structures.apply(call.getArgument(1)));
        return new RecordingStructures(engineMantle);
    }

    private static IrisStructure structure(int maxSizeChunks) {
        IrisStructure structure = new IrisStructure();
        structure.setMaxSizeChunks(maxSizeChunks);
        return structure;
    }

    private static RecordingComponent pass(MantleFlag flag, int radius) {
        return new RecordingComponent(flag.name(), flag, 0, radius, 0, new ArrayList<>());
    }

    @SuppressWarnings("unchecked")
    private static Passes generate(Engine engine, RecordingStructures structures, int x, int z) {
        Mantle<Matter> mantle = mock(Mantle.class);
        MantleChunk<Matter> chunk = mock(MantleChunk.class);
        when(mantle.getChunk(anyInt(), anyInt())).thenReturn(chunk);
        when(chunk.use()).thenReturn(chunk);
        when(mantle.useChunk(anyInt(), anyInt())).thenAnswer(call -> chunk.use());
        doAnswer(call -> {
            Runnable task = call.getArgument(1);
            task.run();
            return null;
        }).when(chunk).raiseFlagSuspend(any(), any(Runnable.class));

        List<String> order = structures.order;
        RecordingComponent carving = new RecordingComponent("carving", ReservedFlag.CARVED, 0, CARVE_BLOCKS, 0, order);
        RecordingComponent objects = new RecordingComponent("objects", ReservedFlag.OBJECT, 2, 0, OBJECT_SOURCE_BLOCKS, order);
        RecordingComponent floating = new RecordingComponent("floating", ReservedFlag.FLOATING_OBJECT, 3, FLOATING_BLOCKS, 0, order);
        new PlanGenerator(engine, mantle, List.of(
                new MantlePass(List.of(carving), 0, 0),
                new MantlePass(List.of(objects), 0, 0),
                new MantlePass(List.of(floating), 0, 0),
                new MantlePass(List.of(structures), 0, 0)
        )).generateMatter(x, z, false, mock(ChunkContext.class));
        return new Passes(carving, objects, floating, structures, order);
    }

    private record Passes(RecordingComponent carving, RecordingComponent objects, RecordingComponent floating,
                          RecordingStructures structures, List<String> order) {
    }

    private static final class RecordingStructures extends IrisStructureComponent {
        private final Set<String> visited = ConcurrentHashMap.newKeySet();
        private final List<String> order = Collections.synchronizedList(new ArrayList<>());

        private RecordingStructures(EngineMantle engineMantle) {
            super(engineMantle);
        }

        @Override
        public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
            visited.add(x + "," + z);
            order.add("structures");
        }
    }

    private static final class RecordingComponent implements MantleComponent {
        private final String name;
        private final MantleFlag flag;
        private final int priority;
        private final int outputRadius;
        private final int inputRadius;
        private final List<String> order;
        private final Set<String> visited = ConcurrentHashMap.newKeySet();

        private RecordingComponent(String name, MantleFlag flag, int priority, int outputRadius, int inputRadius, List<String> order) {
            this.name = name;
            this.flag = flag;
            this.priority = priority;
            this.outputRadius = outputRadius;
            this.inputRadius = inputRadius;
            this.order = order;
        }

        @Override
        public int getPriority() {
            return priority;
        }

        @Override
        public int getRadius() {
            return outputRadius;
        }

        @Override
        public int getInputRadius() {
            return inputRadius;
        }

        @Override
        public EngineMantle getEngineMantle() {
            return null;
        }

        @Override
        public MantleFlag getFlag() {
            return flag;
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public void setEnabled(boolean enabled) {
        }

        @Override
        public void hotload() {
        }

        @Override
        public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
            visited.add(x + "," + z);
            order.add(name);
        }
    }

    private static final class PlanGenerator implements MatterGenerator {
        private final Engine engine;
        private final Mantle<Matter> mantle;
        private final List<MantlePass> components;

        private PlanGenerator(Engine engine, Mantle<Matter> mantle, List<MantlePass> components) {
            EngineMantle engineMantle = mock(EngineMantle.class);
            when(engine.getMantle()).thenReturn(engineMantle);
            when(engineMantle.getEngine()).thenReturn(engine);
            this.engine = engine;
            this.mantle = mantle;
            this.components = components;
        }

        @Override
        public Engine getEngine() {
            return engine;
        }

        @Override
        public Mantle<Matter> getMantle() {
            return mantle;
        }

        @Override
        public int getRadius() {
            return 0;
        }

        @Override
        public int getRealRadius() {
            return 0;
        }

        @Override
        public List<MantlePass> getComponents() {
            return components;
        }
    }
}
