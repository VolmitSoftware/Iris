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

import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.volmlib.util.documentation.Description;

@Description("The cut blocks of a material, for a block whose stairs, slabs or doors should be of something else. Iris finds the ones left out by the block's name.")
public final class MaterialForms {
    @RegistryListBlockType
    @Description("The stairs.")
    private String stairs = "";

    @RegistryListBlockType
    @Description("The slab.")
    private String slab = "";

    @RegistryListBlockType
    @Description("The wall post.")
    private String wall = "";

    @RegistryListBlockType
    @Description("The fence.")
    private String fence = "";

    @RegistryListBlockType
    @Description("The fence gate.")
    private String gate = "";

    @RegistryListBlockType
    @Description("The glass pane or bars.")
    private String pane = "";

    @RegistryListBlockType
    @Description("The door.")
    private String door = "";

    @RegistryListBlockType
    @Description("The trapdoor.")
    private String trapdoor = "";

    @RegistryListBlockType
    @Description("The button.")
    private String button = "";

    @RegistryListBlockType
    @Description("The pressure plate.")
    private String pressurePlate = "";

    @RegistryListBlockType
    @Description("The carpet.")
    private String carpet = "";

    /** The block written for the form; null when Iris should find it. */
    String of(BlockForm form) {
        String block = switch (form) {
            case FULL, WHOLE -> null;
            case STAIRS -> stairs;
            case SLAB -> slab;
            case WALL -> wall;
            case FENCE -> fence;
            case FENCE_GATE -> gate;
            case PANE -> pane;
            case DOOR -> door;
            case TRAPDOOR -> trapdoor;
            case BUTTON -> button;
            case PRESSURE_PLATE -> pressurePlate;
            case CARPET -> carpet;
        };
        return block == null || block.isBlank() ? null : block;
    }
}
