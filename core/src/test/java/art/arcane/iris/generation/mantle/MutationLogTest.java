package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class MutationLogTest {
    @Test
    public void logKeepsPositionsValuesAndFlagsInOrder() {
        NativeBlockState state = new KeyedBlockState("minecraft:stone");
        MutationLog log = MutationLog.of(List.of(
                new ObjectDestinationTransaction.SetMutation(new ObjectDestinationTransaction.DataKey(3, 70, -2, String.class), "marker", true),
                new ObjectDestinationTransaction.CustomBlockMutation(new ObjectDestinationTransaction.DataKey(-17, 4, 40, NativeBlockState.class), state, false)));
        for (int index = 0; index < 100; index++) {
            log.add(index, index + 1, -index, "grow" + index, (index & 1) == 0, (index & 2) == 0,
                    (index & 4) == 0 ? ObjectWaterRule.ENTERS_WATER : (index & 8) == 0 ? ObjectWaterRule.FORCED : ObjectWaterRule.KEEP_OUT);
        }

        assertEquals(102, log.size());
        assertEquals(3, log.x(0));
        assertEquals(70, log.y(0));
        assertEquals(-2, log.z(0));
        assertEquals("marker", log.value(0));
        assertFalse(log.custom(0));
        assertTrue(log.canopy(0));
        assertSame(String.class, log.type(0));
        assertSame(state, log.value(1));
        assertTrue(log.custom(1));
        assertFalse(log.canopy(1));
        assertSame(NativeBlockState.class, log.type(1));
        assertEquals(99, log.x(101));
        assertEquals("grow99", log.value(101));
        assertFalse(log.custom(101));
        assertTrue(log.canopy(98));
        assertFalse(log.canopy(100));
        assertEquals(ObjectWaterRule.KEEP_OUT, log.waterRule(0));
        assertEquals(ObjectWaterRule.ENTERS_WATER, log.waterRule(98));
        assertEquals(ObjectWaterRule.FORCED, log.waterRule(6));
        assertEquals(ObjectWaterRule.KEEP_OUT, log.waterRule(14));
    }

    @Test
    public void mismatchedMutationTypesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> MutationLog.of(List.of(
                new ObjectDestinationTransaction.SetMutation(new ObjectDestinationTransaction.DataKey(0, 4, 0, Integer.class), "text", false))));
    }

    @Test
    public void planSlicesMatchThePlanBuiltFromTheSameMutations() {
        MutationLog log = new MutationLog();
        List<ObjectDestinationTransaction.Mutation> tail = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            int x = (index * 7) - 30;
            int y = 4 + index;
            int z = (index * 5) - 20;
            String value = "value" + (index % 9);
            boolean canopy = index % 4 == 0;
            log.add(x, y, z, value, false, canopy, ObjectWaterRule.KEEP_OUT);
            if (index >= 10) {
                tail.add(new ObjectDestinationTransaction.SetMutation(new ObjectDestinationTransaction.DataKey(x, y, z, String.class), value, canopy));
            }
        }
        ObjectSourcePlan sliced = new ObjectSourcePlan(log, 10, List.of());
        ObjectSourcePlan expected = new ObjectSourcePlan(tail);

        assertEquals(expected.destinationCount(), sliced.destinationCount());
        int total = 0;
        for (int chunkX = -3; chunkX <= 30; chunkX++) {
            for (int chunkZ = -3; chunkZ <= 30; chunkZ++) {
                List<ObjectDestinationTransaction.Mutation> mutations = sliced.mutationsFor(chunkX, chunkZ);
                assertEquals(expected.mutationsFor(chunkX, chunkZ), mutations);
                total += mutations.size();
            }
        }
        assertEquals(54, total);
    }

    @Test
    public void rollbackClearsReferencesAndRefillPreservesAllCoordinatesAndFlags() {
        MutationLog log = new MutationLog();
        NativeBlockState custom = new KeyedBlockState("minecraft:stone");
        ObjectWaterRule[] rules = ObjectWaterRule.values();
        int count = 2051;
        int retained = 0;
        for (int checkpoint : new int[]{1024, 512, 129, 127, 1, 0}) {
            for (int i = retained; i < count; i++) {
                log.add(Integer.MIN_VALUE + i, -i, Integer.MAX_VALUE - i, custom, true, true, ObjectWaterRule.FORCED);
            }
            log.truncate(checkpoint);
            assertEquals(checkpoint, log.size());
            for (int i = checkpoint; i < count; i++) {
                assertNull(log.value(i));
                boolean isCustom = (i & 1) != 0;
                log.add(i, i * 3, -i, isCustom ? custom : "marker", isCustom, (i & 2) != 0, rules[i % rules.length]);
            }
            assertEquals(count, log.size());
            for (int i = 0; i < count; i++) {
                boolean original = i < checkpoint;
                boolean isCustom = original || (i & 1) != 0;
                assertEquals(original ? Integer.MIN_VALUE + i : i, log.x(i));
                assertEquals(original ? -i : i * 3, log.y(i));
                assertEquals(original ? Integer.MAX_VALUE - i : -i, log.z(i));
                assertSame(isCustom ? custom : "marker", log.value(i));
                assertSame(isCustom ? NativeBlockState.class : String.class, log.type(i));
                assertEquals(isCustom, log.custom(i));
                assertEquals(original || (i & 2) != 0, log.canopy(i));
                assertSame(original ? ObjectWaterRule.FORCED : rules[i % rules.length], log.waterRule(i));
            }
            log.truncate(checkpoint);
            retained = checkpoint;
        }
    }
}
