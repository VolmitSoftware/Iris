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
@Description("A square garden with a covered walk around it, as monasteries have.")
@Data
public class IrisCompoundCloister {
    @MinNumber(PackLimits.MIN_CLOISTER_GARDEN)
    @MaxNumber(PackLimits.MAX_CLOISTER_GARDEN)
    @Description("How wide the garden in the middle is, in blocks. An even width is rounded up.")
    private int garden = 11;

    @MinNumber(PackLimits.MIN_CLOISTER_WALK)
    @MaxNumber(PackLimits.MAX_CLOISTER_WALK)
    @Description("How wide the covered walk is, in blocks.")
    private int walk = 3;

    @Description("What its columns and the low wall between them are made of. Unset takes the material of the compound's wall.")
    private IrisMaterialPalette blocks;

    @Description("What the roof over the walk is made of. Unset takes spruce planks.")
    private IrisMaterialPalette roof;

    @Description("What the walk is paved with. Unset takes the floor of the compound's wall.")
    private IrisMaterialPalette floor;
}
