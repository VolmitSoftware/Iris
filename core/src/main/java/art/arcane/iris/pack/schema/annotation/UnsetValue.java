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

package art.arcane.iris.pack.schema.annotation;

import java.util.Locale;

/** Where the value of a setting that is left out comes from. */
public enum UnsetValue {
    /** A fixed number. */
    NUMBER,
    /** Whatever another setting beside it has or brings with it. */
    SETTING,
    /** What the parent has. */
    PARENT,
    /** The way out from the center of its cluster or branch. */
    OUTWARD,
    /** Rolled each time. */
    RANDOM,
    /** As many or as much as fits, or the kind that suits. */
    FITTED,
    /** The outline of an ellipsoid. */
    ELLIPSOID,
    /** The outline of a boulder. */
    BOULDER,
    /** Nothing: what the setting does is left undone. */
    NONE;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
