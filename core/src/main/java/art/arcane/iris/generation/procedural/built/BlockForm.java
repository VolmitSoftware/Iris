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

import art.arcane.volmlib.util.documentation.Description;

@Description("What a block of a role is cut to. The material names the full block; its family gives the others.")
public enum BlockForm {
    @Description("The block as the material names it.")
    FULL("", null, null),
    @Description("The block that fills its whole space, for a material that names a glass pane.")
    WHOLE("", null, null),
    @Description("Stairs.")
    STAIRS("_stairs", null, null),
    @Description("A slab.")
    SLAB("_slab", null, null),
    @Description("A wall post, or a fence for wood.")
    WALL("_wall", null, null),
    @Description("A fence, or a wall post for stone.")
    FENCE("_fence", WALL, null),
    @Description("A fence gate.")
    FENCE_GATE("_fence_gate", null, "minecraft:oak_fence_gate"),
    @Description("A glass pane or bars.")
    PANE("_pane", null, null),
    @Description("Half of a door.")
    DOOR("_door", null, "minecraft:oak_door"),
    @Description("A trapdoor.")
    TRAPDOOR("_trapdoor", null, "minecraft:oak_trapdoor"),
    @Description("A button.")
    BUTTON("_button", null, "minecraft:stone_button"),
    @Description("A pressure plate.")
    PRESSURE_PLATE("_pressure_plate", null, "minecraft:stone_pressure_plate"),
    @Description("A carpet, or a slab for what has none.")
    CARPET("_carpet", SLAB, null);

    private final String ending;
    private final BlockForm instead;
    private final String common;

    BlockForm(String ending, BlockForm instead, String common) {
        this.ending = ending;
        this.instead = instead;
        this.common = common;
    }

    /** What the names of blocks with this form end in. */
    String ending() {
        return ending;
    }

    /** The form a family without this one gives; null when the full block or {@link #common} stands in. */
    BlockForm instead() {
        return this == WALL ? FENCE : instead;
    }

    /** The block used when a family has nothing close; null uses the full block. */
    String common() {
        return common;
    }
}
