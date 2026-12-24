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

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

/** A kind of chimney with its ranges rolled. */
record ChimneyLook(int width, int rise, boolean crooked, boolean pots) {
    /** The least rise with a bend in it. */
    static final int ONE_BEND = 3;
    static final int TWO_BENDS = 6;

    static ChimneyLook of(BuildingChimney kind, RNG rng) {
        int width = Rolled.blocks(kind.width(), 1, 1, PackLimits.MAX_CHIMNEY_WIDTH, rng);
        int rise = Rolled.blocks(kind.rise(), 2, 0, PackLimits.MAX_CHIMNEY_RISE, rng);
        return new ChimneyLook(width, kind.crooked() ? Math.max(ONE_BEND, rise) : rise, kind.crooked(), kind.pots());
    }

    /** Blocks it wants to reach out from the wall. */
    int depth() {
        return width > 1 ? 2 : 1;
    }
}
