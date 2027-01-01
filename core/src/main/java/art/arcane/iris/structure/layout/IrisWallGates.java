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
@Description("The gates of a wall. The site decides where they are: where its roads leave it.")
@Data
public class IrisWallGates {
    @MinNumber(PackLimits.MIN_WALL_GATE_WIDTH)
    @MaxNumber(PackLimits.MAX_WALL_GATE_WIDTH)
    @Description("How wide the way through is, in blocks.")
    private int width = 3;

    @Description("If true two towers flank the way through. If false it is an arch in the wall.")
    private boolean flanked = true;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Objects that stand in place of the generated gates, with the way through them in the middle. Their front faces out, and a procedural object may read how high the walk is above the road from its param rampart.")
    private KList<IrisLayoutPiece> objects = new KList<>();
}
