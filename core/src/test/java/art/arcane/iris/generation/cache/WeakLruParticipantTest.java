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

    @Test
    public void hitsAndReplacementsKeepTheirPlaceAcrossSuccessiveEvictions() {
        WeakLruParticipant participant = participant();
        Holder[] slots = new Holder[512];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = new Holder();
            slots[i].fill(participant, 256L);
        }
        long unit = participant.weightBytes() / slots.length;
        for (int i = 0; i < slots.length; i += 2) participant.hit(slots[i]);
        participant.limit(256L * unit);
        for (int i = 0; i < slots.length; i++) assertEquals(i % 2 == 0, slots[i].value != null);
        slots[0].fill(participant, 256L);
        slots[1].fill(participant, 256L);
        assertNotNull(slots[0].value);
        assertNotNull(slots[1].value);
        assertNull(slots[2].value);
        assertEquals(256L * unit, participant.weightBytes());
        participant.limit(0L);
        for (Holder slot : slots) assertNull(slot.value);
        assertEquals(0L, participant.weightBytes());
    }

    @Test
    public void anOversizeValueCannotEvictEverythingElse() {
        WeakLruParticipant participant = participant();
        Holder first = new Holder();
        Holder second = new Holder();
        first.fill(participant, 256L);
        second.fill(participant, 256L);
        long full = participant.weightBytes();
        participant.limit(full);
        new Holder().fill(participant, full + 1);
        assertEquals(full, participant.weightBytes());
        assertNotNull(first.value);
        second.fill(participant, full + 1);
        assertNull(second.value);
        assertNotNull(first.value);
        assertEquals(full / 2, participant.weightBytes());
        participant.limit(0L);
        assertNull(first.value);
        assertEquals(0L, participant.weightBytes());
    }

    @Test
    public void activeBudgetCanRecoverAfterEviction() {
        MemoryBudget budget = new MemoryBudget(() -> 0L);
        WeakLruParticipant participant = new WeakLruParticipant("test", () -> budget);
        Holder holder = new Holder();
        assertEquals(0L, participant.neededBytes());
        holder.fill(participant, 2048L);
        assertNull(holder.value);
        assertTrue(participant.neededBytes() >= 2048L);
        assertTrue(participant.neededBytes() <= Runtime.getRuntime().maxMemory() / 512L);
        budget.rebalance();
        holder.fill(participant, 2048L);
        assertNotNull(holder.value);
        participant.limit(0L);
        assertNull(holder.value);
        assertEquals(0L, participant.weightBytes());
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
