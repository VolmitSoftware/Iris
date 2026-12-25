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
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Saved objects joined door to door: halls, stairs and rooms built by hand. A piece goes on from another where their doors are of one size and the door of the piece that stands leads to the kind of the other. The doors of an object are listed in the doors folder of the pack.")
@Data
public class IrisAssemblyLayout implements LayoutPlanner {
    @Required
    @ArrayType(type = IrisLayoutPiece.class, min = 1)
    @Description("One of these is the first piece, and the others go on from its doors. On the surface the door in its front stays open as the way in, unless its cuts is off. With nothing in pieces the objects need no doors.")
    private KList<IrisLayoutPiece> start = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("The pieces that go on from the doors of those that stand already. A site that has no room for the min of one of them is not placed.")
    private KList<IrisLayoutPiece> pieces = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Pieces with a door that close the doors nothing goes on from. Empty fills those doors with blocks of the object, as does a door none of them fits.")
    private KList<IrisLayoutPiece> caps = new KList<>();

    @MinNumber(PackLimits.MIN_ASSEMBLY_PIECES)
    @MaxNumber(PackLimits.MAX_ASSEMBLY_PIECES)
    @Description("How many pieces it has, the start included and the caps left out.")
    private ProceduralValue count = ProceduralValue.range(6, 10);

    @Description("Whether the pieces lie under the ground. Those with a sink still stand on the surface, so a start with a cellar leads down to the others.")
    private boolean buried = false;

    @MinNumber(PackLimits.MIN_OPEN_CORNERS)
    @MaxNumber(PackLimits.MAX_OPEN_CORNERS)
    @Description("How many of the four lowest corners of a buried start lie in a cave. A place with fewer or more stays empty, and nothing closes the walls where they meet the cave. At 0 nothing is asked, and caves are kept out.")
    private ProceduralValue openCorners = ProceduralValue.constant(0);

    @MinNumber(PackLimits.MIN_ASSEMBLY_DEPTH)
    @MaxNumber(PackLimits.MAX_ASSEMBLY_DEPTH)
    @Description("How far under the ground the floor of a buried start is, in blocks. It lies deeper where cover asks for more. A placement with the anchor HEIGHT_BAND uses its own height instead.")
    private ProceduralValue depth = ProceduralValue.range(14, 18);

    @MinNumber(PackLimits.MIN_ASSEMBLY_COVER)
    @MaxNumber(PackLimits.MAX_ASSEMBLY_COVER)
    @Description("How much ground is left over every buried piece, in blocks.")
    private int cover = 3;

    @Description("Whether the land is levelled for the pieces on the surface, which are refused where it lies too high or too low. Off, a piece takes its height from the one it goes on from, whatever the land is like, and the start stands on the ground at its middle. A placement with the anchor HEIGHT_BAND gives the start its own height instead, in the ground, over it or over water. Pieces with followGround keep to the ground either way.")
    private boolean levelLand = true;

    @Description("Whether the ground is dug out wherever a piece leaves its box free. Off digs only what its doors lead into and what its walls enclose.")
    private boolean dig = false;

    /** The roles of the site's theme that close doors and keep caves out. */
    public List<String> roles() {
        return List.of(DungeonRole.WALL.key());
    }

    /** Whether nothing of it comes up to the surface. */
    public boolean liesBuried() {
        return buried && start.stream().allMatch(piece -> piece.getSink() == 0);
    }

    /** Whether it is meant to meet a cave instead of keeping it out. */
    boolean meetsCaves() {
        return openCorners.highest() > 0;
    }

    @Override
    public LayoutPlan plan(LayoutContext context) {
        return new AssemblyPlanner(this, context).plan();
    }

    @Override
    public List<IrisLayoutPiece> pieces() {
        List<IrisLayoutPiece> all = new ArrayList<>(start);
        all.addAll(pieces);
        all.addAll(caps);
        return all;
    }
}
