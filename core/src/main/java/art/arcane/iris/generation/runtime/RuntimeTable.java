/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.runtime;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;
import java.util.function.Function;

/**
 * Runtime objects of one kind keyed by the identity of the pack object they were built from. Pack types compare by
 * value, so two equal configurations still get their own runtime object. A builder may resolve other runtime objects
 * from the same table, so entries are built outside the lock and the first one published wins. Lookups take no lock
 * and create nothing, because generation makes them for every noise sample and palette block.
 */
public final class RuntimeTable<C, R> {
    private static final int INITIAL_SLOTS = 16;
    private static final VarHandle ENTRIES = MethodHandles.arrayElementVarHandle(Entry[].class);

    private final Function<C, R> builder;
    /** Open addressing, at most half full, so every search ends at an empty slot. */
    private volatile Entry<R>[] entries = table(INITIAL_SLOTS);
    private int size;

    public RuntimeTable(Function<C, R> builder) {
        this.builder = Objects.requireNonNull(builder, "runtime builder");
    }

    public R get(C config) {
        Objects.requireNonNull(config, "pack object");
        R existing = find(config);
        return existing != null ? existing : publish(config, Objects.requireNonNull(builder.apply(config), "runtime object"));
    }

    @SuppressWarnings("unchecked")
    private R find(C config) {
        Entry<R>[] table = entries;
        int mask = table.length - 1;
        int slot = slot(config, mask);
        Entry<R> entry;
        while ((entry = (Entry<R>) ENTRIES.getAcquire(table, slot)) != null) {
            if (entry.config == config) {
                return entry.runtime;
            }
            slot = slot + 1 & mask;
        }
        return null;
    }

    private synchronized R publish(C config, R built) {
        R raced = find(config);
        if (raced != null) {
            return raced;
        }
        if ((size + 1) * 2 > entries.length) {
            Entry<R>[] larger = table(entries.length * 2);
            for (Entry<R> entry : entries) {
                if (entry != null) {
                    insert(larger, entry);
                }
            }
            entries = larger;
        }
        insert(entries, new Entry<>(config, built));
        size++;
        return built;
    }

    private static <R> void insert(Entry<R>[] table, Entry<R> entry) {
        int mask = table.length - 1;
        int slot = slot(entry.config, mask);
        while (table[slot] != null) {
            slot = slot + 1 & mask;
        }
        ENTRIES.setRelease(table, slot, entry);
    }

    private static int slot(Object config, int mask) {
        int hash = System.identityHashCode(config);
        return (hash ^ hash >>> 16) & mask;
    }

    @SuppressWarnings("unchecked")
    private static <R> Entry<R>[] table(int slots) {
        return new Entry[slots];
    }

    private static final class Entry<R> {
        private final Object config;
        private final R runtime;

        private Entry(Object config, R runtime) {
            this.config = config;
            this.runtime = runtime;
        }
    }
}
