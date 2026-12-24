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

import art.arcane.iris.generation.terrain.IrisMaterialPalette;

/**
 * What stands on one column: a stretch of fence or low wall, or plants. Neighbouring stretches of fence connect, also up
 * and down a step.
 *
 * @param blocks what it is made of; fences, walls and panes get their connections
 * @param height in blocks above the ground
 * @param joins  whether it connects to the stretches beside it, which plants do not
 */
public record GroundFence(IrisMaterialPalette blocks, int height, boolean joins) {
    public GroundFence(IrisMaterialPalette blocks, int height) {
        this(blocks, height, true);
    }
}
