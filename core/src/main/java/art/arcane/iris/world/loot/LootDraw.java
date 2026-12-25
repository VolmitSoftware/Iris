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

package art.arcane.iris.world.loot;

import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

/**
 * Which entries of a loot table a container gets, how many of each, and the slots they end up in. Bukkit, the mods and
 * the chest Studio draws all come from here, so nothing here may name a type of one platform or of the engine.
 */
public final class LootDraw {
    private static final long CONTAINER_SALT = 0x632BE59BD9B4E019L;
    private static final long TABLE_SALT = 0x94D049BB133111EBL;
    private static final long ENTRY_SALT = 0x9E3779B97F4A7C15L;

    private LootDraw() {
    }

    /** Makes the item of a drawn entry with further draws from the same numbers, or null where it gives nothing. */
    public interface Maker<T> {
        T make(IrisLoot entry, int index, RNG rng);
    }

    /** What {@link #spread} has to know about a stack. */
    public interface Stacks<T> {
        int amount(T stack);

        /** Takes {@code amount} items off the stack and returns them as a stack of their own. */
        T take(T stack, int amount);
    }

    /** An entry that is too rare here, sits in another slot or gives nothing uses up a try. */
    public static <T> KList<T> draw(IrisLootTable table, long lootSeed, InventorySlotType slot, int x, int y, int z, Maker<T> maker) {
        KList<T> drawn = new KList<>();
        KList<IrisLoot> entries = table.getLoot();
        if (entries.isEmpty() || table.getMaxTries() <= 0) {
            return drawn;
        }
        RNG rng = tableRng(lootSeed, table, x, y, z);
        int picks = Math.max(0, inclusive(rng, table.getMinPicked(), table.getMaxPicked()));
        for (int tries = 0; drawn.size() < picks && tries < table.getMaxTries(); tries++) {
            int index = rng.nextInt(entries.size());
            IrisLoot entry = entries.get(index);
            if (entry == null || entry.getSlotTypes() != slot || !spatialOneIn(lootSeed, table, index, x, y, z,
                    combinedRarity(entry.getRarity(), table.getRarity()))) {
                continue;
            }
            T item = maker.make(entry, index, rng);
            if (item != null) {
                drawn.add(item);
            }
        }
        return drawn;
    }

    public static int amount(IrisLoot entry, RNG rng) {
        return Math.max(1, inclusive(rng, entry.getMinAmount(), entry.getMaxAmount()));
    }

    /** Splits stacks into the empty slots until none is left, then shuffles all slots. */
    public static <T> void spread(T[] slots, RNG rng, Stacks<T> stacks) {
        int empty = nextEmpty(slots, 0);
        for (int slot = 0; slot < slots.length && empty < slots.length; slot++) {
            T stack = slots[slot];
            if (stack == null || stacks.amount(stack) <= 1) {
                continue;
            }
            slots[empty] = stacks.take(stack, Math.max(1, rng.nextInt(stacks.amount(stack))));
            empty = nextEmpty(slots, empty);
        }
        for (int left = slots.length; left > 1; left--) {
            int other = rng.nextInt(left);
            T swapped = slots[left - 1];
            slots[left - 1] = slots[other];
            slots[other] = swapped;
        }
    }

    public static RNG containerRng(long lootSeed, int x, int y, int z) {
        return new RNG(containerSeed(lootSeed, x, y, z));
    }

    public static long containerSeed(long lootSeed, int x, int y, int z) {
        long seed = mix(lootSeed ^ CONTAINER_SALT);
        seed = mix(seed ^ ((long) x * 0xD6E8FEB86659FD93L));
        seed = mix(seed ^ ((long) y * 0xA5A3564E27F886A7L));
        return mix(seed ^ ((long) z * 0x8CB92BA72F3D8DD7L));
    }

    public static RNG tableRng(long lootSeed, IrisLootTable table, int x, int y, int z) {
        return new RNG(tableSeed(lootSeed, table, x, y, z));
    }

    public static int inclusive(RNG rng, int first, int second) {
        int lower = Math.min(first, second);
        int upper = Math.max(first, second);
        if (lower == upper) {
            return lower;
        }
        long span = (long) upper - lower + 1L;
        return (int) (lower + rng.nextLong(span));
    }

    static long tableSeed(long lootSeed, IrisLootTable table, int x, int y, int z) {
        return mix(containerSeed(lootSeed, x, y, z) ^ stableHash(tableIdentity(table)) ^ TABLE_SALT);
    }

    static boolean spatialOneIn(long lootSeed, IrisLootTable table, int entryIndex, int x, int y, int z, long rarity) {
        if (rarity <= 1L) {
            return true;
        }
        long roll = mix(tableSeed(lootSeed, table, x, y, z) ^ ((long) entryIndex * ENTRY_SALT));
        return new RNG(roll).nextLong(rarity) == 0L;
    }

    private static long combinedRarity(int tableRarity, int entryRarity) {
        long table = Math.max(1, tableRarity);
        long entry = Math.max(1, entryRarity);
        if (table > Long.MAX_VALUE / entry) {
            return Long.MAX_VALUE;
        }
        return table * entry;
    }

    private static String tableIdentity(IrisLootTable table) {
        String loadKey = table.getLoadKey();
        if (loadKey != null && !loadKey.isBlank()) {
            return loadKey;
        }
        String name = table.getName();
        return name == null ? "" : name;
    }

    private static <T> int nextEmpty(T[] slots, int from) {
        int slot = from;
        while (slot < slots.length && slots[slot] != null) {
            slot++;
        }
        return slot;
    }

    private static long stableHash(String value) {
        long hash = 0xCBF29CE484222325L;
        for (int i = 0; i < value.length(); i++) {
            hash ^= value.charAt(i);
            hash *= 0x100000001B3L;
        }
        return mix(hash);
    }

    private static long mix(long value) {
        long mixed = value;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }
}
