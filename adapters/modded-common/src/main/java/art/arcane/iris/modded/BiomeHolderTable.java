/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.modded;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Fixed-capacity open-addressed long-to-holder cache. Sized once and never resized, so there is no
 * stop-the-world clear when it fills: a colliding write past the probe limit simply displaces the entry at
 * the home slot, and the displaced key resolves again on its next lookup. Every cached value is a pure
 * function of its key, so displacement can only cost work, never correctness. Entries are published as one
 * immutable record, which is what keeps a concurrent writer from ever pairing one key with another's value.
 *
 * <p>The slot array is installed on the first put, never in the field initializer. One biome source is
 * constructed per emitted world preset at datapack load, and every create-world screen builds them all, so
 * eager arrays cost tens of megabytes of tables that nothing ever reads. An empty table answers every get
 * with a miss, which is the same answer a cold table gives.
 */
final class BiomeHolderTable<H> {
    private static final int SLOTS = 32768;
    private static final int MASK = SLOTS - 1;
    private static final int PROBE_LIMIT = 8;

    private volatile AtomicReferenceArray<Entry<H>> table;

    H get(int runtimeIdentity, long key) {
        AtomicReferenceArray<Entry<H>> slots = table;
        if (slots == null) {
            return null;
        }
        int home = home(runtimeIdentity, key);
        for (int probe = 0; probe < PROBE_LIMIT; probe++) {
            Entry<H> entry = slots.get((home + probe) & MASK);
            if (entry == null) {
                return null;
            }
            if (entry.runtimeIdentity() == runtimeIdentity && entry.key() == key) {
                return entry.value();
            }
        }
        return null;
    }

    void put(int runtimeIdentity, long key, H value) {
        AtomicReferenceArray<Entry<H>> slots = table;
        if (slots == null) {
            slots = install();
        }
        int home = home(runtimeIdentity, key);
        Entry<H> entry = new Entry<>(runtimeIdentity, key, value);
        for (int probe = 0; probe < PROBE_LIMIT; probe++) {
            int slot = (home + probe) & MASK;
            Entry<H> existing = slots.get(slot);
            if (existing == null
                    || (existing.runtimeIdentity() == runtimeIdentity && existing.key() == key)) {
                slots.set(slot, entry);
                return;
            }
        }
        slots.set(home, entry);
    }

    void evictRuntime(int runtimeIdentity) {
        AtomicReferenceArray<Entry<H>> slots = table;
        if (slots == null) {
            return;
        }
        for (int index = 0; index < slots.length(); index++) {
            Entry<H> entry = slots.get(index);
            if (entry != null && entry.runtimeIdentity() == runtimeIdentity) {
                slots.compareAndSet(index, entry, null);
            }
        }
    }

    private synchronized AtomicReferenceArray<Entry<H>> install() {
        AtomicReferenceArray<Entry<H>> existing = table;
        if (existing != null) {
            return existing;
        }
        AtomicReferenceArray<Entry<H>> created = new AtomicReferenceArray<>(SLOTS);
        table = created;
        return created;
    }

    private static int home(int runtimeIdentity, long key) {
        long mixed = (key ^ ((long) runtimeIdentity * 0xC2B2AE3D27D4EB4FL))
                * 0x9E3779B97F4A7C15L;
        return (int) ((mixed ^ (mixed >>> 32)) & MASK);
    }

    private record Entry<H>(int runtimeIdentity, long key, H value) {
    }
}
