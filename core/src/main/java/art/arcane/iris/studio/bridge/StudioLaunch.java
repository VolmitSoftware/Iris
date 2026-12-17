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

package art.arcane.iris.studio.bridge;

import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.localization.TextKey;

/** How a request to show the studio window ended; every outcome but {@link #OPENED} leaves the bridge link as the only way in. */
public enum StudioLaunch {
    OPENED(null, false),
    /** No studio checkout is set, so the player connects the installed app. */
    LINK_ONLY(RuntimeUiMessages.STUDIO_LINK_READY, false),
    SERVER_GUIS_OFF(RuntimeUiMessages.STUDIO_APP_SERVER_GUIS_OFF, true),
    NO_DISPLAY(RuntimeUiMessages.STUDIO_APP_NO_DISPLAY, true),
    NOT_BUILT(RuntimeUiMessages.STUDIO_APP_NOT_BUILT, true),
    ELECTRON_MISSING(RuntimeUiMessages.STUDIO_APP_ELECTRON_MISSING, true),
    FAILED_TO_START(RuntimeUiMessages.STUDIO_APP_FAILED_TO_START, true);

    private final TextKey message;
    private final boolean failed;

    StudioLaunch(TextKey message, boolean failed) {
        this.message = message;
        this.failed = failed;
    }

    public boolean opened() {
        return this == OPENED;
    }

    /** Whether the server meant to open a window and could not, as opposed to leaving it to the installed app. */
    public boolean failed() {
        return failed;
    }

    public TextKey message() {
        return message;
    }
}
