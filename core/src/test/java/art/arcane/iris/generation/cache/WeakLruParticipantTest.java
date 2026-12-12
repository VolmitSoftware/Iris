package art.arcane.iris.generation.cache;

import art.arcane.iris.generation.memory.MemoryBudget;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WeakLruParticipantTest {
    @Test
    public void limitReleasesLeastRecentlyUsedSlotsFirst() {
        WeakLruParticipant participant = participant();
        Holder first = new Holder();
        Holder second = new Holder();
        first.fill(participant, 1_000L);
        second.fill(participant, 1_000L);
        participant.hit(first);
        long full = participant.weightBytes();
        assertTrue(full > 2_000L);

        participant.limit(full - 1L);

        assertNotNull(first.value);
        assertNull(second.value);
        assertTrue(participant.weightBytes() <= full - 1L);
        assertEquals(1L, participant.meter().hits());
        assertEquals(2L, participant.meter().misses());
    }

    @Test
    public void retainedValuesNeverGrowPastTheLimit() {
        WeakLruParticipant participant = participant();
        Holder first = new Holder();
        first.fill(participant, 1_000L);
        long one = participant.weightBytes();
        participant.limit(one);

        Holder second = new Holder();
        second.fill(participant, 1_000L);

        assertTrue(participant.weightBytes() <= one);
        assertNull(first.value);
        assertNotNull(second.value);
    }

    @Test
    public void zeroLimitReleasesEverything() {
        WeakLruParticipant participant = participant();
        Holder holder = new Holder();
        holder.fill(participant, 64L);

        participant.limit(0L);

        assertEquals(0L, participant.weightBytes());
        assertNull(holder.value);
        holder.fill(participant, 64L);
        assertFalse(participant.weightBytes() > 0L);
    }

    private static WeakLruParticipant participant() {
        MemoryBudget budget = new MemoryBudget(() -> Long.MAX_VALUE / 4L);
        return new WeakLruParticipant("test", () -> budget);
    }

    private static final class Holder extends WeakLruParticipant.Slot {
        private volatile byte[] value;

        private void fill(WeakLruParticipant participant, long bytes) {
            byte[] fresh = new byte[(int) bytes];
            participant.retain(this, () -> value = fresh, bytes, 1L);
        }

        @Override
        protected void release() {
            value = null;
        }
    }
}
