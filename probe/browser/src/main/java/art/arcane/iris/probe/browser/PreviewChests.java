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

package art.arcane.iris.probe.browser;

import art.arcane.iris.world.loot.InventorySlotType;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.LootDraw;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

/** Chests that hold one loot table and nothing else. They stand in a row, chest by chest one block further east. */
final class PreviewChests {
    static final int SLOTS = 27;
    private static final int STACK = 64;
    private static final long SEED = 0L;
    private static final LootDraw.Stacks<Stack> STACKS = new LootDraw.Stacks<>() {
        @Override
        public int amount(Stack stack) {
            return stack.amount;
        }

        @Override
        public Stack take(Stack stack, int amount) {
            stack.amount -= amount;
            return new Stack(stack.entry, amount);
        }
    };

    private final IrisLootTable table;
    private final int[] sizes;

    /** @param sizes how many of each entry one slot holds, 64 for an entry past the end */
    PreviewChests(IrisLootTable table, List<Reading.Part> parts, int[] sizes) {
        this.table = table;
        this.sizes = sizes;
        parts.forEach(PreviewChests::check);
    }

    /**
     * Entry and amount of each slot of chest {@code from}, with entry -1 in an empty one. Behind them stands for each
     * entry how many of the chests {@code from} to {@code to - 1} hold it.
     */
    int[] fill(int from, int to) {
        int[] filled = new int[SLOTS * 2 + table.getLoot().size()];
        for (int chest = from; chest < to; chest++) {
            Stack[] slots = new Stack[SLOTS];
            for (Stack drawn : LootDraw.draw(table, SEED, InventorySlotType.STORAGE, chest, 0, 0, PreviewChests::made)) {
                put(slots, drawn);
            }
            count(slots, filled);
            if (chest == from) {
                LootDraw.spread(slots, LootDraw.containerRng(SEED, chest, 0, 0), STACKS);
                show(slots, filled);
            }
        }
        return filled;
    }

    private static Stack made(IrisLoot entry, int index, RNG rng) {
        String type = entry.getTypeKey();
        boolean nothing = type == null || type.isBlank() || type.equalsIgnoreCase("air") || type.equalsIgnoreCase("minecraft:air");
        return nothing ? null : new Stack(index, LootDraw.amount(entry, rng));
    }

    /** Fills up stacks of the same entry before it takes empty slots. What finds no room is lost, as in the game. */
    private void put(Stack[] slots, Stack drawn) {
        int size = drawn.entry < sizes.length ? Math.max(1, sizes[drawn.entry]) : STACK;
        for (Stack stack : slots) {
            if (stack != null && stack.entry == drawn.entry && stack.amount < size) {
                int moved = Math.min(drawn.amount, size - stack.amount);
                stack.amount += moved;
                drawn.amount -= moved;
            }
        }
        for (int slot = 0; slot < slots.length && drawn.amount > 0; slot++) {
            if (slots[slot] == null) {
                slots[slot] = STACKS.take(drawn, Math.min(drawn.amount, size));
            }
        }
    }

    private static void count(Stack[] slots, int[] filled) {
        boolean[] held = new boolean[filled.length - SLOTS * 2];
        for (Stack stack : slots) {
            if (stack != null && !held[stack.entry]) {
                held[stack.entry] = true;
                filled[SLOTS * 2 + stack.entry]++;
            }
        }
    }

    private static void show(Stack[] slots, int[] filled) {
        for (int slot = 0; slot < SLOTS; slot++) {
            filled[slot * 2] = slots[slot] == null ? -1 : slots[slot].entry;
            filled[slot * 2 + 1] = slots[slot] == null ? 0 : slots[slot].amount;
        }
    }

    /** Iris does not load a pack with these numbers, and they bound the work for a chest. */
    private static void check(Reading.Part part) {
        if (part.value() instanceof IrisLootTable table) {
            check(part, "rarity", table.getRarity(), IrisLootTable.MIN_RARITY, Integer.MAX_VALUE);
            check(part, "minPicked", table.getMinPicked(), IrisLootTable.MIN_MIN_PICKED, IrisLootTable.MAX_PICKED);
            check(part, "maxPicked", table.getMaxPicked(), IrisLootTable.MIN_MAX_PICKED, IrisLootTable.MAX_PICKED);
            check(part, "maxTries", table.getMaxTries(), IrisLootTable.MIN_TRIES, IrisLootTable.MAX_TRIES);
        } else if (part.value() instanceof IrisLoot entry) {
            check(part, "rarity", entry.getRarity(), IrisLoot.MIN_RARITY, Integer.MAX_VALUE);
            check(part, "minAmount", entry.getMinAmount(), IrisLoot.MIN_AMOUNT, IrisLoot.MAX_AMOUNT);
            check(part, "maxAmount", entry.getMaxAmount(), IrisLoot.MIN_AMOUNT, IrisLoot.MAX_AMOUNT);
        }
    }

    private static void check(Reading.Part part, String property, int value, int least, int most) {
        if (value < least || value > most) {
            throw part.place().of(property).problem(value < least ? "Expected at least " + least : "Expected at most " + most);
        }
    }

    private static final class Stack {
        private final int entry;
        private int amount;

        private Stack(int entry, int amount) {
            this.entry = entry;
            this.amount = amount;
        }
    }
}
