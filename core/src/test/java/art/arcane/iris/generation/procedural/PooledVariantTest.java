package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class PooledVariantTest {
    private static final int VARIANTS = 6;

    private Pool pool;

    @Before
    public void bindBlocks() throws Exception {
        pool = new Pool(ProceduralFixture.bind());
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    @Test
    public void onlyTheVariantThatIsPickedIsBaked() {
        for (int seed = 0; seed < 50; seed++) {
            pool.bakes.clear();
            int picked = new RNG(seed).i(VARIANTS);
            IrisObject object = pool.variant(new RNG(seed)).orElseThrow();
            assertEquals("the draw picks from the whole pool", pool.variantKey(picked), object.getLoadKey());
            assertTrue("baked " + pool.bakes, pool.bakes.isEmpty() || pool.bakes.equals(List.of(picked)));
        }
    }

    @Test
    public void aVariantWithoutBlocksGivesWayToTheNext() {
        pool.empty = 2;
        IrisObject object = pool.variant(seedPicking(2)).orElseThrow();
        assertEquals(pool.variantKey(3), object.getLoadKey());
        assertEquals(List.of(2, 3), pool.bakes);
        assertTrue(pool.variant(2).isEmpty());
        assertEquals("known to be empty", List.of(2, 3), pool.bakes);
    }

    @Test
    public void theSizeOfAReleasedVariantIsKeptAndItsObjectIsBakedAgain() {
        PooledVariant variant = pool.pool().getFirst();
        IrisObject first = variant.object().orElseThrow();
        assertSame(first, variant.object().orElseThrow());
        assertEquals(List.of(0), pool.bakes);

        MemoryBudget.Participant participant = participant();
        assertTrue(participant.weightBytes() > first.getBlocks().size());
        assertTrue(participant.meter().hits() > 0L);
        participant.limit(0L);
        assertEquals(0L, participant.weightBytes());

        assertEquals(VariantSize.of(first), variant.size().orElseThrow());
        assertEquals(List.of(0), pool.bakes);
        IrisObject again = variant.object().orElseThrow();
        assertNotSame(first, again);
        assertEquals(VariantSize.of(first), VariantSize.of(again));
        assertEquals(first.getBlocks().size(), again.getBlocks().size());
        assertEquals(List.of(0, 0), pool.bakes);
        participant.limit(Long.MAX_VALUE);
    }

    @Test(timeout = 30000)
    public void aVariantThatIsBeingBakedHoldsUpNoOther() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        pool.slow = 1;
        pool.whileSlow = () -> {
            started.countDown();
            await(goOn);
        };
        Thread slow = Thread.ofPlatform().start(() -> pool.variant(1));
        await(started);
        assertTrue(pool.variant(0).isPresent());
        assertTrue(pool.pool().get(1).largest().isPresent());
        goOn.countDown();
        slow.join();
        assertTrue(pool.variant(1).isPresent());
        assertEquals(List.of(1, 0), pool.bakes);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static RNG seedPicking(int index) {
        long seed = 0;
        while (new RNG(seed).i(VARIANTS) != index) {
            seed++;
        }
        return new RNG(seed);
    }

    private static MemoryBudget.Participant participant() {
        for (MemoryBudget.Participant participant : MemoryBudget.get().participants()) {
            if (participant.name().equals("Procedural object variants")) {
                return participant;
            }
        }
        throw new AssertionError("Procedural variants are not under the memory budget");
    }

    /** Slabs of stone, one block higher from each variant to the next. */
    private static final class Pool extends ProceduralVariants {
        private final NativeBlockState stone = mock(NativeBlockState.class);
        private final List<Integer> bakes = Collections.synchronizedList(new ArrayList<>());
        private volatile int empty = -1;
        private volatile int slow = -1;
        private volatile Runnable whileSlow;

        private Pool(ProceduralFixture fixture) {
            super("pool", 1, VARIANTS, fixture.data());
        }

        @Override
        protected ProceduralShape generate(int index, ProceduralInputs inputs, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
            bakes.add(index);
            if (index == slow) {
                whileSlow.run();
            }
            List<ProceduralBlock> slab = new ArrayList<>();
            for (int x = -4; x < 4 && index != empty; x++) {
                for (int y = 0; y <= index; y++) {
                    slab.add(new ProceduralBlock(x, y - (index + 1) / 2, 0, stone));
                }
            }
            return new ProceduralShape(8, index + 1, 1, slab);
        }

        @Override
        protected Optional<VariantSize> largest(int index, ProceduralInputs inputs, RNG rng) {
            return Optional.of(new VariantSize(8, index + 1, 1, -(index + 1) / 2, index, false));
        }

        @Override
        public boolean takes(String param) {
            return false;
        }

        @Override
        public boolean isTree() {
            return false;
        }
    }
}
