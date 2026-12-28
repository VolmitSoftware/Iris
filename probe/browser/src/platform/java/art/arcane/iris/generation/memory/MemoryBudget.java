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

package art.arcane.iris.generation.memory;

/** A browser does not tell how much memory is left, so every cache gets the same. */
public final class MemoryBudget {
    private static final long SHARE = 16L << 20;
    private static final MemoryBudget FIXED = new MemoryBudget();

    private MemoryBudget() {
    }

    public static MemoryBudget get() {
        return FIXED;
    }

    public void register(Participant participant) {
        participant.limit(SHARE);
    }

    public interface Participant {
        void limit(long bytes);
    }
}
