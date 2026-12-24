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
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A ditch all around a wall, with its fluid at one level. Where the land is too uneven for that there is none.")
@Data
public class IrisWallMoat {
    @MinNumber(PackLimits.MIN_MOAT_WIDTH)
    @MaxNumber(PackLimits.MAX_MOAT_WIDTH)
    @Description("How wide it is, in blocks.")
    private int width = 5;

    @MinNumber(PackLimits.MIN_MOAT_DEPTH)
    @MaxNumber(PackLimits.MAX_MOAT_DEPTH)
    @Description("How deep it is, in blocks.")
    private int depth = 4;

    @Description("If true a fluid stands in it. If false it is dry.")
    private boolean wet = true;

    @Description("What stands in it. Unset takes water.")
    private IrisMaterialPalette fluid;

    @Description("The ground under the fluid. Unset takes gravel, coarse dirt and clay.")
    private IrisMaterialPalette bed;

    @Description("What the bridges to the gates are made of. Unset takes spruce planks.")
    private IrisMaterialPalette bridge;
}
