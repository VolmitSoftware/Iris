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

package art.arcane.iris.generation.mantle;

/** What one placer did with the objects it tried in a chunk. */
final class ObjectPlacementCounts {
    private int attempts;
    private int placed;
    private int rejected;
    private int nullObjects;
    private int errors;

    void attempted() {
        attempts++;
    }

    void placed() {
        placed++;
    }

    void rejected() {
        rejected++;
    }

    void nullObject() {
        nullObjects++;
    }

    void failed() {
        errors++;
    }

    void add(ObjectPlacementCounts other) {
        attempts += other.attempts;
        placed += other.placed;
        rejected += other.rejected;
        nullObjects += other.nullObjects;
        errors += other.errors;
    }

    String describe() {
        return " objectAttempts=" + attempts
                + " objectPlaced=" + placed
                + " objectRejected=" + rejected
                + " objectNull=" + nullObjects
                + " objectErrors=" + errors;
    }
}
