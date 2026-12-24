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

package art.arcane.iris.structure.layout;

import java.util.Locale;

/** The roles of the site's theme a dungeon is built from. */
enum DungeonRole {
    WALL,
    FLOOR,
    CEILING,
    TRIM,
    PILLAR,
    STEPS,
    DOOR,
    /** Posts and beams. */
    FRAME,
    LIGHT,
    RUBBLE,
    /** The way through a tunnel. */
    PATH,
    /** The walls of a labyrinth. */
    MAZE,
    /** The walls and the bottom of a cleft. */
    ROCK,
    /** What bridges and galleries are laid with. */
    BOARDS,
    /** The railings of both. */
    FENCE;

    private final String key = name().toLowerCase(Locale.ROOT);

    /** As a material writes it, like {@code pillar}. */
    String key() {
        return key;
    }
}
