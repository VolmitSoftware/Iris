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

package art.arcane.iris.modded;

import art.arcane.iris.localization.RuntimeProgressMessages;
import art.arcane.volmlib.util.localization.TextKey;

/** What a studio waits for before its chunks generate, with the share of the opening that is done by then. */
public enum ModdedStudioStage {
    PACK(RuntimeProgressMessages.STUDIO_STAGE_PREPARE_WORLD_PACK, 0.02D),
    LEVEL(RuntimeProgressMessages.STUDIO_STAGE_CREATE_WORLD, 0.10D),
    GENERATOR(RuntimeProgressMessages.STUDIO_STAGE_PREPARE_GENERATOR, 0.14D);

    private final TextKey text;
    private final double progress;

    ModdedStudioStage(TextKey text, double progress) {
        this.text = text;
        this.progress = progress;
    }

    public TextKey text() {
        return text;
    }

    public double progress() {
        return progress;
    }
}
