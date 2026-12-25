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

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.localization.TextKey;

/** Why a layout does not fit at a place. */
public enum LayoutRefusal {
    /** The pack has none of the objects it is made of. */
    NO_OBJECTS(RuntimeUiMessages.LAYOUT_NO_OBJECTS),
    NO_ROOM(RuntimeUiMessages.LAYOUT_NO_ROOM),
    TOO_STEEP(RuntimeUiMessages.LAYOUT_TOO_STEEP),
    WATER(RuntimeUiMessages.LAYOUT_WATER),
    HOLLOW_GROUND(RuntimeUiMessages.LAYOUT_HOLLOW_GROUND),
    /** Fewer or more corners of the start lie in a cave than the layout asks for. */
    NOT_AT_A_CAVE(RuntimeUiMessages.LAYOUT_NOT_AT_A_CAVE),
    WRONG_BIOME(RuntimeUiMessages.LAYOUT_WRONG_BIOME),
    OUTSIDE_WORLD(RuntimeUiMessages.LAYOUT_OUTSIDE_WORLD);

    private final TextKey message;

    LayoutRefusal(TextKey message) {
        this.message = message;
    }

    /** The reason in the reader's language, to follow a colon. */
    public String text() {
        return IrisLanguage.plain(message);
    }
}
