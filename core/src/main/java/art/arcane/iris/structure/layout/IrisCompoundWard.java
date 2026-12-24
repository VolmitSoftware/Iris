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

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A second wall inside the first one, around the main building.")
@Data
public class IrisCompoundWard {
    @Description("Its wall.")
    private IrisLayoutWall wall = new IrisLayoutWall();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("The buildings that share it with the main building.")
    private KList<IrisLayoutPiece> buildings = new KList<>();

    @MinNumber(PackLimits.MIN_COMPOUND_BUILDINGS)
    @MaxNumber(PackLimits.MAX_COMPOUND_BUILDINGS)
    @Description("How many buildings share it. It has more where the least numbers of the entries add up to more.")
    private ProceduralValue count = ProceduralValue.constant(2);
}
