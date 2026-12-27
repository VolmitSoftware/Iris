package art.arcane.iris.world.history;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisEngineData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandIn;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInRequest;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.invocation.InvocationOnMock;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class StandInSearchTest {
    private static final Set<String> ASKED = Set.of("minecraft:stronghold");
    private static final IrisStructureLocator.StandIn KEEP = new IrisStructureLocator.StandIn("minecraft:stronghold", 6, -2, new IrisPosition(100, 12, -30));

    private final IrisEngine engine = mock(IrisEngine.class);
    private final GenerationHistory history = mock(GenerationHistory.class);
    private final IrisEngineData data = new IrisEngineData();

    @Before
    public void bindEngine() {
        IrisComplex complex = mock(IrisComplex.class);
        GenerationHistoryRuntimeRouter router = mock(GenerationHistoryRuntimeRouter.class);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getEngineData()).thenReturn(data);
        when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.of(router));
        when(router.history()).thenReturn(history);
        when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
        when(history.isActiveUnowned(anyInt(), anyInt())).thenReturn(true);
        when(history.semantics(anyInt(), anyInt())).thenReturn(Optional.empty());
        runs(1);
    }

    private void runs(int packs) {
        GenerationManifest manifest = mock(GenerationManifest.class);
        when(manifest.activations()).thenReturn(IntStream.range(0, packs).mapToObj(pack -> mock(GenerationActivation.class)).toList());
        when(history.manifest()).thenReturn(manifest);
    }

    private StandIn search(boolean unexplored, Function<InvocationOnMock, IrisStructureLocator.StandIn> answer) {
        try (MockedStatic<IrisStructureLocator> structures = mockStatic(IrisStructureLocator.class)) {
            structures.when(() -> IrisStructureLocator.locateStandIn(eq(engine), eq(ASKED), eq(10), eq(20), eq(100), eq(5_000L), any(), any(), anyLong()))
                    .thenAnswer(answer::apply);
            return StandInSearch.nearest(engine, new StandInRequest(ASKED, 10, 20, 100, unexplored, 5_000L));
        }
    }

    @Test
    public void leadsToTheGoalOfTheStructure() {
        assertEquals(new StandIn("minecraft:stronghold", 100, 12, -30), search(false, call -> KEEP));
        assertNull(search(false, call -> null));
        assertTrue("an eye of ender leads to the same one again", data.getMapped().isEmpty());
    }

    @Test
    public void everyMapLeadsToAnotherOne() {
        search(true, call -> KEEP);
        assertEquals(Set.of(Cache.key(6, -2)), data.getMapped());

        assertNull(search(true, call -> {
            assertFalse(call.<IrisStructureLocator.CandidateFilter>getArgument(6).accept(6, -2));
            assertTrue(call.<IrisStructureLocator.CandidateFilter>getArgument(6).accept(7, -2));
            return null;
        }));
        assertNull(search(false, call -> {
            assertTrue(call.<IrisStructureLocator.CandidateFilter>getArgument(6).accept(6, -2));
            return null;
        }));
    }

    @Test
    public void aGeneratedChunkCountsOnlyWhenAStructureStartsInIt() {
        when(history.semantics(1, 0)).thenReturn(Optional.of(ChunkGenerationSemantics.builder(1, 0, 1L).seal().build()));
        when(history.semantics(2, 0)).thenReturn(Optional.of(ChunkGenerationSemantics.builder(2, 0, 1L).addStructure("keep", 35, 70, 3).seal().build()));
        when(history.isActiveUnowned(3, 0)).thenReturn(false);

        search(false, call -> {
            IrisStructureLocator.CandidateFilter filter = call.getArgument(6);
            assertTrue("not generated yet", filter.accept(0, 0));
            assertFalse(filter.accept(1, 0));
            assertTrue(filter.accept(2, 0));
            assertFalse("land of an older pack", filter.accept(3, 0));
            return null;
        });
    }

    @Test
    public void theLandOfAnOlderPackAnswersWithWhatIsRecorded() {
        when(history.isActiveUnowned(6, 0)).thenReturn(false);
        when(history.findRecorded(any(), any())).thenAnswer(call -> {
            GenerationSemanticIndex.Query query = call.getArgument(0);
            assertEquals("keep", query.key());
            assertEquals(840, query.maxChunkRadius());
            Predicate<ChunkGenerationSemantics> eligible = call.getArgument(1);
            assertTrue(eligible.test(ChunkGenerationSemantics.builder(6, 0, 1L).build()));
            assertFalse("the plan of this pack answers there", eligible.test(ChunkGenerationSemantics.builder(7, 0, 2L).build()));
            return Optional.of(new GenerationSemanticIndex.Match(GenerationSemanticIndex.SemanticKind.STRUCTURE, "keep",
                    new GenerationSemanticIndex.ChunkReference(6, 0, 1L), Optional.of(new ChunkGenerationSemantics.BlockPosition(100, 73, 5))));
        });

        search(false, call -> {
            assertEquals("one pack made all the land", List.of(), call.<IrisStructureLocator.OlderStarts>getArgument(7).nearest(Set.of("keep"), 840));
            return null;
        });
        runs(2);
        search(false, call -> {
            assertEquals(List.of(new IrisStructureLocator.OlderStart("keep", 6, 0, new IrisPosition(100, 73, 5))),
                    call.<IrisStructureLocator.OlderStarts>getArgument(7).nearest(Set.of("keep"), 840));
            return null;
        });
    }
}
