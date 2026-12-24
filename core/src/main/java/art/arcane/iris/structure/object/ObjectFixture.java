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

package art.arcane.iris.structure.object;

import java.util.List;

/**
 * What one block of a baked object holds beyond its block state.
 *
 * @param loot    loot tables for a container, the pack's or the game's; one is rolled
 * @param spawner the entity a spawner makes; null for none
 * @param marker  the pack marker spawns are attached to; null for none
 * @param sign    the lines of a sign
 */
public record ObjectFixture(List<String> loot, String spawner, String marker, List<String> sign) {
    public ObjectFixture {
        loot = List.copyOf(loot);
        sign = List.copyOf(sign);
    }

    /** What a pack wrote for a block; null when that leaves a plain block. */
    public static ObjectFixture of(List<String> loot, String spawner, String marker, List<String> sign) {
        List<String> tables = loot == null ? List.of() : loot.stream().filter(table -> table != null && !table.isBlank()).toList();
        List<String> lines = sign == null ? List.of() : sign.stream().map(line -> line == null ? "" : line).toList();
        String entity = spawner == null || spawner.isBlank() ? null : spawner;
        String spawns = marker == null || marker.isBlank() ? null : marker;
        return tables.isEmpty() && lines.isEmpty() && entity == null && spawns == null
                ? null : new ObjectFixture(tables, entity, spawns, lines);
    }

    /** Whether the loot table is the game's; the pack's own have no namespace. */
    public static boolean isGameTable(String table) {
        return table.indexOf(':') >= 0;
    }

    /** Whether the block may only end up in one place: a scaled chest must not become eight chests. */
    public boolean single() {
        return !loot.isEmpty() || spawner != null || !sign.isEmpty();
    }
}
