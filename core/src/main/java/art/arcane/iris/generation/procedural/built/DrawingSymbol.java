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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralFixture;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.IntegerOptions;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.volmlib.util.documentation.Description;

@Description("What a character in the rows of a drawing stands for. Set a fixture for a block of its own, or a role to cut one from a material.")
public final class DrawingSymbol {
    /** As many characters as there are quarter turns. */
    private static final int TURNS = 4;

    @Required
    @FreeText
    @Description("The character in the rows, anything but a space. Four characters, such as ^>v<, stand for the block turned by 0, 90, 180 and 270 degrees.")
    private String symbol = "";

    @Description("If true it takes away what earlier parts placed there, such as the inside of a room. Below the ground the object stands on, the position is dug out.")
    private boolean clear = false;

    @Description("The block, with what it holds. A bed brings its other half. A direction written on the block counts with its front to the south and turns with the drawing.")
    private ProceduralFixture fixture;

    @FreeText
    @Description("The material role the block is cut from when it has no fixture. Unset, it is the part's own role.")
    private String role = "";

    @Description("What it is cut to when it has no fixture.")
    private BlockForm form = BlockForm.FULL;

    @IntegerOptions({0, 90, 180, 270})
    @Description("Degrees it is turned clockwise from facing the front. Stairs and beds have their back to the first row at 0. Set it on a whole block to lay a log down; unset, logs stand.")
    @Unset(UnsetValue.NONE)
    private Integer turn;

    @Description("If true a slab, stair or trapdoor takes the upper half of its spot.")
    private boolean upper = false;

    @RegistryListResource(IrisMarker.class)
    @Description("The marker placed on it when it has no fixture, such as one that lays a cushion on a chair.")
    private String marker = "";

    String symbol() {
        return symbol == null ? "" : symbol;
    }

    boolean isSound() {
        return (symbol().length() == 1 || symbol().length() == TURNS) && symbol().indexOf(' ') < 0;
    }

    boolean clear() {
        return clear;
    }

    /** The block one of its characters stands for. */
    FurnitureBlock block(int character) {
        return FurnitureBlock.of(fixture, role, form, (turn == null ? 0 : turn) + 90 * character, upper, marker);
    }

    /** How that block is cut and turned. */
    BlockShape shape(int character) {
        boolean stands = fixture == null && (form == null || form == BlockForm.FULL) && turn == null && symbol().length() == 1;
        return stands ? BlockShape.FULL : block(character).shape(BlockFace.NORTH);
    }
}
