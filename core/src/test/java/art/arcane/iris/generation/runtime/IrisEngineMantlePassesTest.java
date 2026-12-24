package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.mantle.MantleComponent;
import art.arcane.iris.generation.mantle.MantlePass;
import art.arcane.iris.generation.mantle.MatterGenerationPhase;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisEngineMantlePassesTest {
    private static final MatterGenerationPhase TERRAIN = MatterGenerationPhase.TERRAIN;
    private static final MatterGenerationPhase CONTENT = MatterGenerationPhase.CONTENT;

    @Test
    public void overworldPassesRunNoFartherThanTheObjectsReadTerrain() {
        Map<Integer, List<MantleComponent>> overworld = passes(component(CONTENT, 0, 119), component(CONTENT, 0, 97), component(CONTENT, 0, 0, 294, true));

        List<MantlePass> common = IrisEngineMantle.passes(overworld, MantleComponent::getCommonOutputRadius);
        assertEquals(List.of(11, 10, 9, 0, 0, 0), runs(common));
        assertEquals(11, common.getFirst().keepChunkRadius());

        List<MantlePass> structures = IrisEngineMantle.passes(overworld, MantleComponent::getOutputRadius);
        assertEquals(List.of(29, 28, 27, 19, 19, 19), runs(structures));
        assertEquals(29, structures.getFirst().keepChunkRadius());
    }

    @Test
    public void objectsRunWhereALaterPassWritesAndReadTerrainFromThere() {
        List<MantlePass> writesFar = IrisEngineMantle.passes(passes(component(CONTENT, 0, 119), component(CONTENT, 48, 0)), MantleComponent::getCommonOutputRadius);

        assertEquals(List.of(14, 13, 12, 3, 3), runs(writesFar));
        assertEquals(14, writesFar.getFirst().keepChunkRadius());
    }

    @Test
    public void aChunkStaysForTheFarthestReader() {
        assertEquals(29, keep(component(CONTENT, 0, 119), component(CONTENT, 0, 400)));
        assertEquals(29, keep(component(CONTENT, 0, 400), component(CONTENT, 0, 97)));
        assertEquals(29, keep(component(CONTENT, 0, 400)));
    }

    @Test
    public void aChunkStaysForReadersWithoutATerrainPassBeforeThem() {
        Map<Integer, List<MantleComponent>> passes = Map.of(0, List.of(component(CONTENT, 0, 119)));

        MantlePass objects = IrisEngineMantle.passes(passes, MantleComponent::getCommonOutputRadius).getFirst();
        assertEquals(0, objects.passChunkRadius());
        assertEquals(8, objects.keepChunkRadius());
    }

    @Test
    public void aComponentThatIsSwitchedOffNeedsNothing() {
        assertEquals(11, keep(component(CONTENT, 0, 119), component(CONTENT, 48, 400, 48, false)));
    }

    private static int keep(MantleComponent... content) {
        return IrisEngineMantle.passes(passes(content), MantleComponent::getCommonOutputRadius).getFirst().keepChunkRadius();
    }

    private static List<Integer> runs(List<MantlePass> passes) {
        return passes.stream().map(MantlePass::passChunkRadius).toList();
    }

    /** Caves, loose rock and rivers, then the given content, one pass each. */
    private static Map<Integer, List<MantleComponent>> passes(MantleComponent... content) {
        Map<Integer, List<MantleComponent>> passes = new HashMap<>();
        passes.put(0, List.of(component(TERRAIN, 1, 0)));
        passes.put(1, List.of(component(TERRAIN, 0, 16)));
        passes.put(2, List.of(component(TERRAIN, 16, 16)));
        for (MantleComponent component : content) {
            passes.put(passes.size(), List.of(component));
        }
        return passes;
    }

    private static MantleComponent component(MatterGenerationPhase phase, int output, int input) {
        return component(phase, output, input, output, true);
    }

    private static MantleComponent component(MatterGenerationPhase phase, int common, int input, int output, boolean enabled) {
        MantleComponent component = mock(MantleComponent.class);
        when(component.getGenerationPhase()).thenReturn(phase);
        when(component.getOutputRadius()).thenReturn(output);
        when(component.getCommonOutputRadius()).thenReturn(common);
        when(component.getInputRadius()).thenReturn(input);
        when(component.isEnabled()).thenReturn(enabled);
        return component;
    }
}
