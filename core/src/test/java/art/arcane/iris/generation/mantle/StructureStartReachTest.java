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
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.StructureDistribution;
import art.arcane.iris.structure.placement.StructurePlacementGrid;
import art.arcane.iris.structure.object.ObjectPlaceMode;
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
import java.util.LinkedHashSet;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
    public void aStartReachesExactlyAsFarAsItsStructureWrites() {
        for (int cell : new int[]{-3, 0, 2}) {
            IrisStructurePlacement town = town("town", 64);
            int[] start = start(town, cell, -cell);
            IrisStructureComponent component = component(engine(town), town, 6);
            for (int[] side : SIDES) {
                assertTrue(component.touches(start[0] + side[0] * 6, start[1] + side[1] * 6));
                assertFalse(component.touches(start[0] + side[0] * 7, start[1] + side[1] * 7));
                assertTrue(component.touches(start[0] + side[0] * 2, start[1] + side[1] * 2));
            }
            assertTrue(component.touches(start[0], start[1]));
            assertEquals(6 * 16, component.getOutputRadius());
        }
    }

    @Test
    public void aStartTellsHowFarDownItBuildsWhereItTouches() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = ChunkArea.around(start[0], start[1], 2);
        StructureStartReach planned = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> new StructureStartReach.Footprint() {
            @Override
            public ChunkArea widest() {
                return possible;
            }

            @Override
            public ChunkArea exact() {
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
    public void aChunkNeedsTheStartsThatTouchItAndItsOwn() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, -2, 1);
        IrisStructureComponent component = component(engine(town), town, 6);
        List<DistantInvocation> invocation = List.of(new DistantInvocation(start[0], start[1], ChunkArea.around(start[0], start[1], 6)));

        assertEquals(invocation, component.getDistantInvocations(start[0], start[1]));
        assertEquals(invocation, component.getDistantInvocations(start[0] - 6, start[1] + 2));
        assertEquals(List.of(), component.getDistantInvocations(start[0] - 7, start[1] + 2));
    }

    @Test
    public void aSiteTouchesItsOwnGroundWhereverItMovedAndNothingElse() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = new ChunkArea(start[0] + 2, start[1] - 4, start[0] + 5, start[1] - 1);
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> StructureStartReach.Footprint.of(site));

        for (int x = start[0] - 8; x <= start[0] + 8; x++) {
            for (int z = start[1] - 8; z <= start[1] + 8; z++) {
                assertEquals(x + "," + z, site.contains(x, z), reach.isTouched(x, z));
            }
        }
        assertEquals(List.of(new DistantInvocation(start[0], start[1], site)), reach.touching(start[0], start[1]));
        assertEquals(List.of(), reach.touching(start[0] + 1, start[1]));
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

        assertEquals(List.of(), reach.touching(start[0], start[1]));
        assertFalse(reach.isTouched(start[0] + 1, start[1]));
        assertFalse(reach.isAwaited(start[0], start[1], (x, z) -> false));
        assertEquals(1, asked.get());
    }

    @Test
    public void anAnswerThatIsNotFinalNeverShrinksTheReach() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea site = ChunkArea.around(start[0], start[1], 1);
        ChunkArea possible = ChunkArea.around(start[0], start[1], 6);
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

            assertTrue(reach.isTouched(start[0] + 6, start[1]));
            assertEquals(List.of(new DistantInvocation(start[0], start[1], possible)), reach.touching(start[0] + 6, start[1]));
            answer.set((placement, chunkX, chunkZ, farthest) -> StructureStartReach.Footprint.of(site));
            assertFalse(reach.isTouched(start[0] + 6, start[1]));
            assertTrue(reach.isTouched(start[0] + 1, start[1]));
        }
    }

    @Test
    public void aStartReachesTheTreesItsPiecesMayClear() {
        IrisStructurePlacement hut = town("hut", 64);
        IrisStructurePlacement fortress = elsewhere("fortress");
        int[] start = start(hut, 1, -1);
        IrisStructureComponent component = component(engine(hut, fortress), Map.of("hut", structure(2), "fortress", structure(8)),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20), ReservedFlag.FLOATING_OBJECT, pass(ReservedFlag.FLOATING_OBJECT, 9)));

        assertTrue(component.touches(start[0] + 5, start[1]));
        assertFalse(component.touches(start[0] + 6, start[1]));

        hut.setUnderground(true);
        int[] buried = start(hut, 1, -1);
        IrisStructureComponent underground = component(engine(hut, fortress), Map.of("hut", structure(2), "fortress", structure(8)),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20)));
        assertTrue(underground.touches(buried[0] + 2, buried[1]));
        assertFalse(underground.touches(buried[0] + 3, buried[1]));
    }

    @Test
    public void aStartReachesTheTerrainItsVacuumPulls() {
        IrisStructurePlacement hut = town("hut", 64);
        IrisStructurePlacement fortress = elsewhere("fortress");
        int[] start = start(hut, 0, 1);
        IrisStructureComponent component = component(engine(hut, fortress),
                Map.of("hut", structure(2).setPlaceMode(ObjectPlaceMode.VACUUM_HIGH), "fortress", structure(8)), Map.of());

        assertTrue(component.touches(start[0], start[1] - 4));
        assertFalse(component.touches(start[0], start[1] - 5));
    }

    @Test
    public void theLargestStructureReachesTheTreesItMayClearToo() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        IrisStructureComponent component = component(engine(town), Map.of("town", structure(6)),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20)));

        assertEquals(6 * 16 + 40, component.getOutputRadius());
        assertTrue(component.touches(start[0] - 9, start[1]));
        assertFalse(component.touches(start[0] - 10, start[1]));
    }

    @Test
    public void aBuriedLayoutReachesTheTreesItsGroundWorksClear() {
        IrisStructurePlacement vault = town("vault", 64).setUnderground(true);
        int[] start = start(vault, 0, 0);
        IrisStructureComponent component = component(engine(vault),
                Map.of("vault", structure(2).setLayout(new IrisStructureLayout())),
                Map.of(ReservedFlag.OBJECT, pass(ReservedFlag.OBJECT, 20)));

        assertTrue(component.touches(start[0] + 5, start[1]));
        assertFalse(component.touches(start[0] + 6, start[1]));
    }

    @Test
    public void onlyAChunkInDoubtTakesTheCloserLook() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        ChunkArea widest = ChunkArea.around(start[0], start[1], 3);
        ChunkArea exact = ChunkArea.around(start[0], start[1], 1);
        AtomicInteger looks = new AtomicInteger();
        AtomicBoolean unsure = new AtomicBoolean(true);
        StructureStartReach reach = reach(engine(town), town, (placement, chunkX, chunkZ, possible) -> new StructureStartReach.Footprint() {
            @Override
            public ChunkArea widest() {
                return widest;
            }

            @Override
            public ChunkArea exact() {
                looks.incrementAndGet();
                if (unsure.get()) {
                    ProvisionalSampling.mark();
                }
                return exact;
            }
        });

        assertFalse(reach.isTouched(start[0] + 4, start[1]));
        assertEquals(0, looks.get());
        assertTrue(reach.isTouched(start[0] + 3, start[1]));
        unsure.set(false);
        assertFalse(reach.isTouched(start[0] + 3, start[1]));
        assertTrue(reach.isTouched(start[0] + 1, start[1]));
        assertEquals(List.of(new DistantInvocation(start[0], start[1], exact)), reach.touching(start[0], start[1] - 1));
        assertEquals(2, looks.get());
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
        assertTrue(reach.isTouched(near[0] + 1, near[1]));
        assertEquals(1, looked.size());

        assertEquals(List.of(ChunkArea.around(near[0], near[1], 1)), reach.reaching(ahead));
        assertEquals(List.of(), reach.reaching(ChunkArea.around(near[0] + 3, near[1], 1)));
        assertEquals(List.of(), reach.reaching(ChunkArea.around(far[0], far[1], 1)));

        List<Runnable> again = new ArrayList<>();
        reach.plan(ahead, again::add);
        assertEquals(List.of(), again);
        assertTrue(reach.isTouched(far[0], far[1]));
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
                assertEquals(x + "," + z, isCovered(town, 7, x, z) || isCovered(hut, 1, x, z), reach.isTouched(x, z));
            }
        }
    }

    @Test(timeout = 60_000L)
    public void theStartsNearAChunkAreLookedAtSideBySide() {
        IrisStructurePlacement town = town("town", 64);
        IrisStructurePlacement castle = town("castle", 64);
        int[] one = start(town, 0, 0);
        int[] other = start(castle, 0, 0);
        CountDownLatch looking = new CountDownLatch(2);
        StructureStartReach reach = new StructureStartReach(engine(town, castle), 0, List.of(town, castle),
                (IrisStructurePlacement ignored) -> 40 * 16, (placement, chunkX, chunkZ, possible) -> {
            looking.countDown();
            try {
                assertTrue("the other start waits for this one", looking.await(30, TimeUnit.SECONDS));
            } catch (InterruptedException interruption) {
                throw new IllegalStateException(interruption);
            }
            return StructureStartReach.Footprint.of(ChunkArea.around(chunkX, chunkZ, 1));
        });

        assertEquals(List.of(new DistantInvocation(one[0], one[1], ChunkArea.around(one[0], one[1], 1))), reach.touching(one[0], one[1]));
        assertEquals(List.of(new DistantInvocation(other[0], other[1], ChunkArea.around(other[0], other[1], 1))), reach.touching(other[0], other[1]));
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

        assertTrue(reach.isTouched(placed[0] + 4, placed[1]));
        assertFalse(reach.isTouched(skipped[0] + 4, skipped[1]));
        assertEquals(List.of(), reach.touching(skipped[0], skipped[1]));
    }

    @Test
    public void biomesAreLookedUpOnlyWhereAStartCouldCoverTheChunk() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        Engine engine = engine(town);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getComplex()).thenReturn(complex);
        StructureStartReach reach = reach(engine, town, POSSIBLE);

        reach.isTouched(start[0] + 7, start[1]);
        verify(engine, never()).getComplex();
        reach.isTouched(start[0] + 6, start[1]);
        verify(engine, atLeastOnce()).getComplex();
        clearInvocations(engine);
        reach.isTouched(start[0] - 6, start[1]);
        verify(engine, never()).getComplex();
    }

    @Test
    public void aNewPackRevisionDropsTheOldStarts() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 0, 0);
        Engine engine = engine(town);
        AtomicInteger revision = new AtomicInteger();
        when(engine.getCacheID()).thenAnswer(call -> revision.get());
        IrisStructureComponent component = component(engine, town, 6);

        assertTrue(component.touches(start[0] + 6, start[1]));
        engine.getDimension().setStructures(new KList<>());
        revision.incrementAndGet();
        assertFalse(component.touches(start[0] + 6, start[1]));
    }

    @Test
    public void aChunkOutOfRangeRunsThePassesOfAWorldWithoutTheStructure() {
        IrisStructurePlacement town = town("town", 64);
        for (int cell : new int[]{-2, 1}) {
            int[] start = start(town, cell, cell);
            for (int[] side : SIDES) {
                int x = start[0] + side[0] * 7;
                int z = start[1] + side[1] * 7;
                Passes without = generate(engine(), component(engine(), null, 0), x, z);
                Engine engine = engine(town);
                Passes with = generate(engine, component(engine, town, 6), x, z);

                assertEquals(without.carving.visited, with.carving.visited);
                assertEquals(without.objects.visited, with.objects.visited);
                assertEquals(without.floating.visited, with.floating.visited);
                assertEquals(Set.of(x + "," + z), with.structures.visited);
            }
        }
    }

    @Test
    public void aCoveredChunkRunsTheStartAndFinishesItsFootprintFirst() {
        IrisStructurePlacement town = town("town", 64);
        for (int cell : new int[]{-2, 1}) {
            int[] start = start(town, cell, cell);
            for (int[] side : SIDES) {
                for (int distance : new int[]{0, 1, 6}) {
                    Engine engine = engine(town);
                    Passes passes = generate(engine, component(engine, town, 6),
                            start[0] + side[0] * distance, start[1] + side[1] * distance);

                    assertTrue(passes.structures.visited.contains(start[0] + "," + start[1]));
                    int floating = Math.ceilDiv(FLOATING_BLOCKS, 16);
                    assertCovers(passes.objects.visited, start, 6);
                    assertCovers(passes.floating.visited, start, 6 + floating);
                    assertCovers(passes.carving.visited, start, 6 + Math.ceilDiv(OBJECT_SOURCE_BLOCKS, 16));
                    assertTrue(passes.order.indexOf("floating") > passes.order.lastIndexOf("objects"));
                    assertTrue(passes.order.indexOf("structures") > passes.order.lastIndexOf("floating"));
                }
            }
        }
    }

    @Test
    public void aStartAddsTheChunksItTouchesAndNotTheGroundBetween() {
        IrisStructurePlacement town = town("town", 64);
        int[] start = start(town, 1, -2);
        int x = start[0] + 6;
        int z = start[1];
        Engine engine = engine(town);
        Passes passes = generate(engine, component(engine, town, 6), x, z);
        int floating = Math.ceilDiv(FLOATING_BLOCKS, 16);
        int carving = Math.ceilDiv(CARVE_BLOCKS + OBJECT_SOURCE_BLOCKS + FLOATING_BLOCKS, 16);

        assertEquals(both(start, 0, x, z, 0), passes.structures.visited);
        assertEquals(both(start, 6 + floating, x, z, floating), passes.floating.visited);
        assertEquals(both(start, 6 + floating, x, z, floating), passes.objects.visited);
        assertEquals(both(start, 6 + carving, x, z, carving), passes.carving.visited);
    }

    @Test
    public void aChunkIsAwaitedWhileAStartThatWritesIntoItIsNotBuilt() {
        IrisStructurePlacement town = town("town", 64);
        for (int cell : new int[]{-3, 0, 2}) {
            int[] start = start(town, cell, -cell);
            Set<String> built = new LinkedHashSet<>();
            IrisStructureComponent component = component(engine(town), town, 6);
            Mantle<Matter> mantle = flagged(ReservedFlag.JIGSAW, built);
            when(component.getEngineMantle().getMantle()).thenReturn(mantle);
            for (int[] side : SIDES) {
                assertTrue(component.awaits(start[0] + side[0] * 6, start[1] + side[1] * 6));
                assertFalse(component.awaits(start[0] + side[0] * 7, start[1] + side[1] * 7));
            }
            assertTrue(component.awaits(start[0], start[1]));

            built.add(start[0] + "," + start[1]);
            for (int[] side : SIDES) {
                assertFalse(component.awaits(start[0] + side[0] * 6, start[1] + side[1] * 6));
            }
        }
    }

    @Test
    public void onlyTheStructuresThatReachAChunkCountPastTheCommonRadius() {
        IrisStructurePlacement town = town("town", 64);
        IrisStructureComponent component = component(engine(town), town, 6);

        assertEquals(6 * 16, component.getOutputRadius());
        assertEquals(0, component.getCommonOutputRadius());
    }

    @SuppressWarnings("unchecked")
    private static Mantle<Matter> flagged(MantleFlag flag, Set<String> chunks) {
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.hasLoadedFlag(anyInt(), anyInt(), eq(flag)))
                .thenAnswer(call -> chunks.contains(call.getArgument(0) + "," + call.getArgument(1)));
        return mantle;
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

    private static Set<String> both(int[] start, int aroundStart, int chunkX, int chunkZ, int aroundChunk) {
        Set<String> chunks = square(start[0], start[1], aroundStart);
        chunks.addAll(square(chunkX, chunkZ, aroundChunk));
        return chunks;
    }

    private static Set<String> square(int chunkX, int chunkZ, int chunks) {
        Set<String> square = new LinkedHashSet<>();
        for (int x = chunkX - chunks; x <= chunkX + chunks; x++) {
            for (int z = chunkZ - chunks; z <= chunkZ + chunks; z++) {
                square.add(x + "," + z);
            }
        }
        return square;
    }

    private static void assertCovers(Set<String> visited, int[] start, int chunks) {
        for (int x = start[0] - chunks; x <= start[0] + chunks; x++) {
            for (int z = start[1] - chunks; z <= start[1] + chunks; z++) {
                assertTrue(x + "," + z, visited.contains(x + "," + z));
            }
        }
    }

    private static IrisStructurePlacement town(String key, int spacing) {
        IrisStructurePlacement placement = new IrisStructurePlacement()
                .setDistribution(StructureDistribution.RANDOM_SPREAD).setSpacing(spacing).setSeparation(spacing / 2);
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
        EngineMantle engineMantle = mock(EngineMantle.class);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getRegisteredComponents()).thenReturn(passes);
        IrisData data = mock(IrisData.class);
        when(engineMantle.getData()).thenReturn(data);
        structures.forEach((String key, IrisStructure structure) ->
                when(data.load(eq(IrisStructure.class), eq(key), eq(false))).thenReturn(structure));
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
