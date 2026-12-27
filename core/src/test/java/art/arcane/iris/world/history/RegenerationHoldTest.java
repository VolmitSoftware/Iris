package art.arcane.iris.world.history;

import art.arcane.volmlib.util.math.ChunkSpiral;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RegenerationHoldTest {
    private final Map<RegenerationPosition, Chunk> held = new HashMap<>();
    private final Set<RegenerationPosition> missing = new HashSet<>();
    private final Map<RegenerationPosition, CompletableFuture<Void>> light = new HashMap<>();
    private int most;

    private final class Chunk implements RegenerationPass.Held {
        private final RegenerationPosition position;

        private Chunk(RegenerationPosition position) {
            this.position = position;
        }

        @Override
        public CompletableFuture<Boolean> loaded() {
            return CompletableFuture.supplyAsync(() -> !missing.contains(position));
        }

        @Override
        public CompletableFuture<?> light() {
            return light.getOrDefault(position, CompletableFuture.completedFuture(null));
        }

        @Override
        public void close() {
            light.forEach((written, lit) -> assertTrue("dark at " + position, lit.isDone() || !written.isWithin(1, position.x(), position.z())));
            assertTrue("closed once", held.remove(position, this));
        }
    }

    private RegenerationPass.Held load(int x, int z) {
        Chunk chunk = new Chunk(new RegenerationPosition(x, z));
        assertNull("held once at a time", held.put(chunk.position, chunk));
        most = Math.max(most, held.size());
        return chunk;
    }

    @Test
    public void aLargeAreaNeverHoldsMoreThanTheChunksAroundOneTurn() throws Exception {
        try (RegenerationHold hold = new RegenerationHold(this::load)) {
            for (int[] turn : ChunkSpiral.centerOut(0, 0, 12)) {
                assertTrue(hold.moveTo(turn[0], turn[1]));
                for (int offsetX = -2; offsetX <= 2; offsetX++) {
                    for (int offsetZ = -2; offsetZ <= 2; offsetZ++) {
                        assertTrue(held.containsKey(new RegenerationPosition(turn[0] + offsetX, turn[1] + offsetZ)));
                    }
                }
                hold.written(turn[0], turn[1]);
            }
        }
        assertEquals(25, most);
        assertTrue(held.isEmpty());
    }

    @Test
    public void onlyAMissingChunkIsPassedOver() throws Exception {
        missing.add(new RegenerationPosition(1, 0));
        try (RegenerationHold hold = new RegenerationHold(this::load)) {
            assertTrue(hold.moveTo(0, 0));
            assertFalse(hold.moveTo(1, 0));
            assertTrue(hold.moveTo(2, 0));
        }
    }

    @Test
    public void aWrittenChunkAndThoseBesideItWaitForTheirLight() throws Exception {
        CompletableFuture<Void> pending = new CompletableFuture<>();
        light.put(new RegenerationPosition(0, 0), pending);
        try (RegenerationHold hold = new RegenerationHold(this::load)) {
            hold.moveTo(0, 0);
            hold.written(0, 0);
            hold.moveTo(1, 0);
            assertFalse(held.containsKey(new RegenerationPosition(-2, 0)));
            assertFalse(pending.isDone());

            pending.completeAsync(() -> null, CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS));
            hold.moveTo(6, 0);
            assertTrue(pending.isDone());
        }
    }
}
