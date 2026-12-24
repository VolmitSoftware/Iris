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
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("dungeon-entrance")
@Accessors(chain = true)
@NoArgsConstructor
@Description("The way into a dungeon.")
@Data
public class IrisDungeonEntrance {
    @Description("How it is entered.")
    private DungeonWay way = DungeonWay.STAIRS;

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("One of these stands over the stairs or the shaft, like a mausoleum or a mine head. Its middle needs open floor: a shaft goes down there, and stairs go down from there to the back. Empty leaves an opening with a low wall around it.")
    private KList<IrisLayoutPiece> top = new KList<>();

    @MinNumber(PackLimits.MIN_DUNGEON_CAVE_REACH)
    @MaxNumber(PackLimits.MAX_DUNGEON_CAVE_REACH)
    @Description("How far away a cave may be for the first room to open into it, in blocks. Only used when nothing leads to the surface.")
    private int caveReach = 24;
}
