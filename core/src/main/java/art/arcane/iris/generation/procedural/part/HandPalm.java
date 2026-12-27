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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

@Description("The palm of a hand.")
public final class HandPalm {
    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How wide the palm is, as a multiple of what it usually is.")
    private ProceduralValue width = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How long the palm is, as a multiple of what it usually is.")
    private ProceduralValue length = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How thick the palm is, as a multiple of what it usually is.")
    private ProceduralValue thickness = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far up the fingers are joined by skin, from 0 to 1.")
    private ProceduralValue web = ProceduralValue.constant(0.1);

    public ProceduralValue width() {
        return width == null ? ProceduralValue.constant(1) : width;
    }

    public ProceduralValue length() {
        return length == null ? ProceduralValue.constant(1) : length;
    }

    public ProceduralValue thickness() {
        return thickness == null ? ProceduralValue.constant(1) : thickness;
    }

    public ProceduralValue web() {
        return web == null ? ProceduralValue.constant(0.1) : web;
    }
}
