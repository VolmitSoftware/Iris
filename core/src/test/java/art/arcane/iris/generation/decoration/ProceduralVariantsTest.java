package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class ProceduralVariantsTest {
    @Test
    public void bakedVariantsAreWeighedFromTheirBlocksAndRebakedAfterRelease() {
        NativeBlockState stone = mock(NativeBlockState.class);
        ProceduralVariants variants = new ProceduralVariants();
        AtomicInteger bakes = new AtomicInteger();

        KList<IrisObject> first = variants.get(() -> bake(bakes, stone));
        assertSame(first, variants.get(() -> bake(bakes, stone)));
        assertEquals(1, bakes.get());

        MemoryBudget.Participant participant = participant();
        assertTrue(participant.weightBytes() > first.get(0).getBlocks().size());
        assertTrue(participant.meter().hits() > 0L);
        participant.limit(0L);
        assertEquals(0L, participant.weightBytes());

        KList<IrisObject> rebaked = variants.get(() -> bake(bakes, stone));
        assertNotSame(first, rebaked);
        assertEquals(2, bakes.get());
        assertEquals(first.get(0).getBlocks().size(), rebaked.get(0).getBlocks().size());
        participant.limit(Long.MAX_VALUE);
    }

    private static KList<IrisObject> bake(AtomicInteger bakes, NativeBlockState state) {
        bakes.incrementAndGet();
        IrisObject object = new IrisObject(8, 8, 8);
        for (int x = 0; x < 8; x++) {
            for (int y = 0; y < 8; y++) {
                object.setUnsigned(x, y, 0, state);
            }
        }
        KList<IrisObject> baked = new KList<>();
        baked.add(object);
        return baked;
    }

    private static MemoryBudget.Participant participant() {
        for (MemoryBudget.Participant participant : MemoryBudget.get().participants()) {
            if (participant.name().equals("Procedural object variants")) {
                return participant;
            }
        }
        throw new AssertionError("Procedural variants are not under the memory budget");
    }
}
