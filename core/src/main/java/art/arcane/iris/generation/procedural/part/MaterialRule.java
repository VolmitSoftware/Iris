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

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;

@Description("Swaps a material's block where its conditions hold, such as moss on top faces or a cap on the highest blocks. Use minecraft:air to erode blocks away.")
public final class MaterialRule {
    @Description("Turn off to skip this rule and keep its position in the list.")
    private boolean enabled = true;

    public boolean enabled() { return enabled; }

    @RegistryListBlockType
    @Description("The block to swap in. Ignored when palette is set.")
    private String block;

    @Description("A noise palette to swap in.")
    private IrisMaterialPalette palette;

    @MinNumber(0)
    @Description("If above 0, the palette changes every this many blocks of height, for strata.")
    private int bands = 0;

    @Description("The chance a block that meets the conditions is swapped. A curve runs from the bottom (0) to the top (1) of the object.")
    private ProceduralValue chance = ProceduralValue.constant(1);

    @Description("How the chance is spread over the blocks.")
    private PartPattern pattern = PartPattern.RANDOM;

    @MinNumber(1)
    @Description("The size of the patches in blocks for the PATCHES pattern.")
    private double scale = 3;

    @Description("Only swaps blocks within this stretch of the object's height, from the bottom (0) to the top (1).")
    private ProceduralSpan height;

    @Description("Only swaps blocks within this stretch of their own part, from its base (0) to its tip (1).")
    private ProceduralSpan along;

    @Description("Only swaps blocks open to the air on this side.")
    private RuleFace face;

    @Description("Only swap blocks in this part of the shape.")
    private MaterialSite site = MaterialSite.ANY;

    @Description("Optional noise in object columns, such as a moisture or weathering map.")
    private IrisGeneratorStyle field;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Only columns at or above this sample pass when a field is set.")
    private ProceduralValue threshold = ProceduralValue.constant(0.5);

    public MaterialSite site() { return site == null ? MaterialSite.ANY : site; }
    public IrisGeneratorStyle field() { return field; }
    public ProceduralValue threshold() { return threshold == null ? ProceduralValue.constant(0.5) : threshold; }

    public BlockChoice choice() {
        return new BlockChoice(block, palette, bands);
    }

    public ProceduralValue chance() {
        return chance == null ? ProceduralValue.constant(1) : chance;
    }

    public PartPattern pattern() {
        return pattern == null ? PartPattern.RANDOM : pattern;
    }

    public double scale() {
        return scale;
    }

    public ProceduralSpan height() {
        return height;
    }

    public ProceduralSpan along() {
        return along;
    }

    public RuleFace face() {
        return face;
    }
}
