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

import art.arcane.iris.generation.procedural.part.ProceduralDecoration;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Rooms and corridors under the ground: crypts, dungeons and mines. The theme gives their materials by role: wall, floor, ceiling, trim, pillar, steps, door, light and rubble for masonry, frame and path for tunnels, maze for the walls of a labyrinth. A role the theme leaves out uses the wall, or a block that suits it.")
@Data
public class IrisDungeonLayout implements LayoutPlanner {
    @ArrayType(type = IrisDungeonStage.class)
    @Description("Required rooms in construction order. The first is the entrance and the last the end. Leave empty for a random main path. Count can add side rooms and Loops can add shortcuts.")
    private KList<IrisDungeonStage> route = new KList<>();

    @MinNumber(PackLimits.MIN_DUNGEON_ROOMS)
    @MaxNumber(PackLimits.MAX_DUNGEON_ROOMS)
    @Description("How many rooms it has, the first and the end room included.")
    private ProceduralValue count = ProceduralValue.range(9, 13);

    @MinNumber(PackLimits.MIN_DUNGEON_LEVELS)
    @MaxNumber(PackLimits.MAX_DUNGEON_LEVELS)
    @Description("How many levels it has, one below the other and joined by stairs.")
    private ProceduralValue levels = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many of the rooms lie on side branches instead of the way from the entrance to the end room.")
    private double branches = 0.4;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many of the side branches lead down to the level below instead of staying on their own. On the lowest level they stay.")
    private double branchesDown = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many extra corridors join rooms that are already connected, per room. 0 leaves only one way to every room.")
    private double loops = 0.25;

    @MinNumber(PackLimits.MIN_DUNGEON_SPACING)
    @MaxNumber(PackLimits.MAX_DUNGEON_SPACING)
    @Description("How long the corridors between rooms are, in blocks. Where rooms are in the way they get longer.")
    private ProceduralValue spacing = ProceduralValue.range(8, 14);

    @MinNumber(PackLimits.MIN_DUNGEON_DEPTH)
    @MaxNumber(PackLimits.MAX_DUNGEON_DEPTH)
    @Description("How far under the ground at the entrance the floor of the first level is, in blocks. A placement that starts underground uses its own height instead.")
    private ProceduralValue depth = ProceduralValue.range(14, 18);

    @MinNumber(PackLimits.MIN_DUNGEON_COVER)
    @MaxNumber(PackLimits.MAX_DUNGEON_COVER)
    @Description("How much rock is left over every room and corridor, in blocks.")
    private int cover = 4;

    @Description("The way in.")
    private IrisDungeonEntrance entrance = new IrisDungeonEntrance();

    @ArrayType(type = IrisDungeonCorridor.class)
    @Description("The kinds of corridors between the rooms. Every corridor is one of them. Empty builds vaulted ones.")
    private KList<IrisDungeonCorridor> corridors = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Saved corridors and stairs that lead from room to room, joined door to door. Each needs two or more doors, and rooms without doors of their own take any. Where none fits a corridor is dug, as for the way in and for loops.")
    private KList<IrisLayoutPiece> passages = new KList<>();

    @ArrayType(type = IrisDungeonRoom.class)
    @Description("Rooms built from the theme. Empty builds plain ones, unless rooms are given.")
    private KList<IrisDungeonRoom> chambers = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Saved or procedural rooms used among the generated ones. Their front is where they are entered; a corridor breaks through the middle of a wall. Saved rooms with doors are entered through any of those, and the rest of their walls stays closed.")
    private KList<IrisLayoutPiece> rooms = new KList<>();

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("One of these is the end room. Empty builds endChamber.")
    private KList<IrisLayoutPiece> end = new KList<>();

    @Description("The end room when no saved or procedural one is given. It has a platform at its far end.")
    private IrisDungeonRoom endChamber = new IrisDungeonRoom().setShape(DungeonRoomShape.HALL)
            .setWidth(ProceduralValue.range(11, 13)).setLength(ProceduralValue.range(15, 19)).setHeight(ProceduralValue.range(6, 7));

    @ArrayType(type = IrisLayoutPiece.class)
    @Description("Saved objects with a door that close the doors of rooms and passages nothing goes on from. Empty fills those doors, as does a door none of them fits.")
    private KList<IrisLayoutPiece> caps = new KList<>();

    @ArrayType(type = IrisDungeonContent.class)
    @Description("What the rooms and corridors hold.")
    private KList<IrisDungeonContent> contents = new KList<>();

    @ArrayType(type = ProceduralDecoration.class)
    @Description("What grows over the rooms and corridors as they decay, such as vines or cobwebs. The layout's decay scales the chances.")
    private KList<ProceduralDecoration> overgrowth = new KList<>();

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many of the places for a lamp are lit, from 0 (dark) to 1 (all). Decay puts lamps out.")
    private double lights = 0.5;

    @Override
    public LayoutPlan plan(LayoutContext context) {
        return new DungeonPlanner(this, context.throughWalls()).plan();
    }

    @Override
    public List<IrisLayoutPiece> pieces() {
        List<IrisLayoutPiece> pieces = new ArrayList<>(entrance.getTop());
        pieces.addAll(rooms);
        pieces.addAll(end);
        pieces.addAll(passages);
        pieces.addAll(caps);
        for (IrisDungeonContent content : contents) {
            pieces.addAll(content.getObjects());
        }
        return pieces;
    }

    /** The roles of the site's theme it is built from. */
    public List<String> roles() {
        return Arrays.stream(DungeonRole.values()).map(DungeonRole::key).toList();
    }

    /** It builds its own rooms, so it stands without any object of the pack. */
    @Override
    public boolean needsObjects() {
        return false;
    }
}
