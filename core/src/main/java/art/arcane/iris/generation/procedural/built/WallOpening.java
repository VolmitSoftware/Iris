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
 * A window, an outside door or the way into a bay window.
 *
 * @param start  the first block along the run
 * @param bottom the height of its lowest block
 * @param look   the kind of window; null for doors and the ways into bay windows
 * @param box    whether plants stand under the window
 */
record WallOpening(Kind kind, WallRun run, int start, int width, int bottom, int height, WindowLook look, boolean box) {
    enum Kind {
        FRONT_DOOR,
        /** Leads outside at the back: to a court, a flat roof or a balcony. */
        SIDE_DOOR,
        WINDOW,
        /** Leads into a bay window, which closes it. */
        ORIEL
    }

    static WallOpening door(Kind kind, WallRun run, int start, int width, int bottom, int height) {
        return new WallOpening(kind, run, start, width, bottom, height, null, false);
    }

    int end() {
        return start + width - 1;
    }

    WallOpening movedOut(int blocks) {
        return blocks == 0 ? this : new WallOpening(kind, run.movedOut(blocks), start, width, bottom, height, look, box);
    }

    WallOpening upTo(int rows) {
        return new WallOpening(kind, run, start, width, bottom, rows, look, box);
    }

    /** Whether it is in a wall that runs at an angle, where no wall stands beside the glass. */
    boolean isSlanted() {
        return look != null && look.slanted();
    }

    boolean isDoor() {
        return kind == Kind.FRONT_DOOR || kind == Kind.SIDE_DOOR;
    }
}
