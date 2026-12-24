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

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;

@Description("Whether an object may be flipped left to right, which makes a second shape out of one without turning its front away.")
public enum ObjectMirror {
    @Description("Always as it was made.")
    NONE,
    @Description("Flipped or not at random, half the time each.")
    RANDOM;

    /** The object, or its mirror image when that is what {@code rng} rolls. */
    public IrisObject drawn(IrisObject object, RNG rng) {
        return this == RANDOM && object != null && rng.nextBoolean() ? MirrorImages.of(object) : object;
    }
}
