package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandMissingException;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.SampleLand;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class LandBiomeHoldersTest {
    private static final int RUNTIME = 7;
    private static final int SHIFT = 8;
    private static final int FLOOR = 80;
    /** Below this land Y lies an ocean, above it a plain. */
    private static final int CHANGE = 64;

    private final LandBiomeHolders<String> holders = new LandBiomeHolders<>(key -> key);

    @Test
    public void biomesMoveWithTheGround() {
        LandRuntime runtime = layered();
        LandBiomeHolders.Chunk<String> chunk = holders.chunk(RUNTIME, runtime, 2, 2);
        int changed = CHANGE + SampleLand.OFFSET + SHIFT;
        for (int worldY = -200; worldY < 400; worldY++) {
            String expected = worldY < changed ? "minecraft:ocean" : "minecraft:plains";
            assertEquals("Y " + worldY, expected, chunk.at(1, worldY, 3));
            assertEquals("Y " + worldY, expected, holders.at(RUNTIME, runtime, 36, worldY, 44));
        }
    }

    @Test
    public void columnsOfIrisHaveNoAnswer() {
        SampleLand land = new SampleLand();
        assertNull(holders.at(RUNTIME, land, 0, 60, 40));
        assertNull(holders.nowhere(RUNTIME, land, 0, 40));
        assertNull(holders.chunk(RUNTIME, land, 0, 2).at(1, 60, 2));
        assertEquals("minecraft:plains", holders.chunk(RUNTIME, land, 0, 2).at(2, 60, 2));
        assertNull(holders.chunk(RUNTIME, land, 9, 2));
        assertNull(holders.at(RUNTIME, null, 40, 60, 40));
        assertNull(holders.nowhere(RUNTIME, null, 40, 40));
        assertNull(holders.chunk(RUNTIME, null, 2, 2));
        assertEquals(Set.of(), holders.possible(RUNTIME, null));
    }

    @Test
    public void missingBiomesAreNamed() {
        LandBiomeHolders<String> without = new LandBiomeHolders<>(key -> key.endsWith("ocean") ? null : key);
        LandMissingException failure = assertThrows(LandMissingException.class, () -> without.possible(RUNTIME, new SampleLand()));
        assertEquals(List.of("the biome minecraft:ocean"), failure.missing());
    }

    @Test
    public void everyRuntimeIsAskedOnceUntilItRetires() {
        List<String> asked = new ArrayList<>();
        LandBiomeHolders<String> counted = new LandBiomeHolders<>(key -> {
            asked.add(key);
            return key;
        });
        LandRuntime before = new SampleLand();
        LandRuntime after = new SampleLand();
        counted.possible(1, before);
        int once = asked.size();
        for (int i = 0; i < 3; i++) {
            counted.possible(1, before);
            counted.possible(2, after);
        }
        assertEquals(2 * once, asked.size());
        counted.evictRuntime(1);
        counted.possible(2, after);
        assertEquals(2 * once, asked.size());
        counted.possible(1, before);
        assertEquals(3 * once, asked.size());
    }

    private static LandRuntime layered() {
        Land land = new SampleLand().land();
        LandBlocks blocks = mock(LandBlocks.class);
        when(blocks.minY()).thenReturn(SampleLand.MIN_Y);
        when(blocks.height()).thenReturn(SampleLand.HEIGHT);
        when(blocks.biome(anyInt(), anyInt(), anyInt())).thenAnswer(cell ->
                biome(SampleLand.MIN_Y + cell.<Integer>getArgument(1) * 4));
        LandPlan plan = mock(LandPlan.class);
        when(plan.reach(anyInt(), anyInt())).thenReturn(LandPlan.Reach.LAND);
        when(plan.shift(anyInt(), anyInt())).thenReturn(SHIFT);
        LandRuntime runtime = mock(LandRuntime.class);
        when(runtime.lands()).thenReturn(List.of(land));
        when(runtime.plan()).thenReturn(plan);
        when(runtime.chunk(any(), anyInt(), anyInt())).thenReturn(blocks);
        when(runtime.move(anyInt(), anyInt())).thenReturn(new ColumnMove(SampleLand.MIN_Y, FLOOR, SHIFT));
        when(runtime.biome(any(), anyInt(), anyInt(), anyInt())).thenAnswer(block -> biome(block.getArgument(2)));
        return runtime;
    }

    private static int biome(int landY) {
        return landY < CHANGE ? SampleLand.OCEAN : SampleLand.PLAINS;
    }
}
