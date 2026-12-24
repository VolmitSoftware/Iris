/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.generation.procedural.built.MaterialForms;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;

import java.util.Collections;
import java.util.List;

@Snippet("procedural-material")
@Description("The blocks of one role. Logs are turned along the part they belong to, and leaves get decay distances.")
public final class ProceduralMaterial {
    @Required
    @FreeText
    @Description("The role the parts refer to, such as wood, leaves, rock or cap.")
    private String role = "main";

    @LocalReference(value = "themes[].materials[].role", open = true)
    @Description("The role of the theme's material it takes instead of the one for its own role, such as a theme's stone for the walls of a tower among timber houses.")
    private String takes = "";

    @RegistryListBlockType
    @Description("The block. Ignored when palette is set.")
    private String block = "minecraft:stone";

    @Description("A noise palette mixing several blocks.")
    private IrisMaterialPalette palette;

    @MinNumber(0)
    @Description("If above 0, the palette changes every this many blocks of height, for strata.")
    private int bands = 0;

    @Description("If true stepped edges are rounded off with stairs and slabs of the same material.")
    private boolean smooth = false;

    @Description("Blocks used for this material's stairs, slabs, fences and doors instead of the ones named after its block.")
    private MaterialForms forms;

    @Description("Swaps for blocks that meet conditions; the first rule that applies wins.")
    @ArrayType(type = MaterialRule.class)
    private List<MaterialRule> rules = List.of();

    /** A material a layout falls back on. */
    public static ProceduralMaterial of(String role, String block) {
        ProceduralMaterial material = new ProceduralMaterial();
        material.role = role;
        material.block = block;
        return material;
    }

    public String role() {
        return role == null ? "main" : role;
    }

    /** The role of the theme's material that replaces this one. */
    public String themeRole() {
        return takes == null || takes.isBlank() ? role() : takes;
    }

    /** This material for another role. */
    ProceduralMaterial as(String role) {
        if (role.equals(role())) {
            return this;
        }
        ProceduralMaterial copy = new ProceduralMaterial();
        copy.role = role;
        copy.block = block;
        copy.palette = palette;
        copy.bands = bands;
        copy.smooth = smooth;
        copy.forms = forms;
        copy.rules = rules;
        return copy;
    }

    public BlockChoice choice() {
        return new BlockChoice(block, palette, bands);
    }

    /** Its blocks as a palette, for builders that work without parts. */
    public IrisMaterialPalette blocks() {
        return palette != null || block == null ? palette : new IrisMaterialPalette().qclear().qadd(block);
    }

    public boolean smooth() {
        return smooth;
    }

    /** The cut blocks the material names itself; null when Iris finds them all. */
    public MaterialForms forms() {
        return forms;
    }

    public List<MaterialRule> rules() {
        return rules == null ? List.of() : Collections.unmodifiableList(rules);
    }
}
