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

package art.arcane.iris.generation.procedural.built;

/**
 * A window or outside door.
 *
 * @param start  the first block along the run
 * @param bottom the height of its lowest block
 * @param box    whether plants stand under the window
 */
record WallOpening(Kind kind, WallRun run, int start, int width, int bottom, int height, boolean box) {
    enum Kind {
        FRONT_DOOR,
        /** Leads outside at the back: to a court, a flat roof or a balcony. */
        SIDE_DOOR,
        WINDOW
    }

    int end() {
        return start + width - 1;
    }

    boolean isDoor() {
        return kind != Kind.WINDOW;
    }
}
