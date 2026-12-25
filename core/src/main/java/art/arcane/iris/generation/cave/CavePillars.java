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

package art.arcane.iris.generation.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Setter;

import java.util.List;
import java.util.Optional;

/** The pillars of a {@link CaveCavern}: columns of rock left standing from floor to ceiling. */
@Setter
@Description("Rock columns left standing inside caverns.")
public final class CavePillars {
    @MinNumber(6)
    @MaxNumber(256)
    @Description("Rough distance between pillars in blocks, 6 to 256. A range changes over about " + CaveCavern.VALUE_CHANGE_SIZES + " room sizes.")
    private CaveValue spacing = CaveValue.of(22);

    @MinNumber(1)
    @MaxNumber(64)
    @Description("Rough thickness of a pillar at its middle, in blocks, 1 to 64. Pillars widen towards floor and ceiling. A range changes over about "
            + CaveCavern.VALUE_CHANGE_SIZES + " room sizes.")
    private CaveValue thickness = CaveValue.of(4);

    @MinNumber(1)
    @MaxNumber(16)
    @Description("How many times more ground a pillar covers at floor and ceiling than at its middle, 1 to 16. 1 gives straight columns. A range changes over about "
            + CaveCavern.VALUE_CHANGE_SIZES + " room sizes.")
    private CaveValue flare = CaveValue.of(4);

    @MinNumber(8)
    @MaxNumber(512)
    @Description("Blocks over which the pillars change with height, 8 to 512, so they lean, pinch and break off. Detail under about 12 blocks is lost. A range changes over about "
            + CaveCavern.VALUE_CHANGE_SIZES + " room sizes. Leave out for columns that run straight from floor to ceiling.")
    private CaveValue vertical;

    @Description("Noise that places the pillars. Scaled to spacing, so its zoom has no effect; a fracture stays in blocks. Leave out for evenly scattered pillars.")
    private IrisGeneratorStyle style;

    @ArrayType(type = CavePillarForm.class, min = 1)
    @Description("Silhouettes the pillars pick from. Each pillar measures the floor and ceiling where it stands. flare, vertical and style have no effect with forms. Leave out for round columns that widen into floor and ceiling.")
    private KList<CavePillarForm> forms = new KList<>();

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Share of the places a pillar could stand in that have one, 0 to 1. A range from 0 leaves clearings. Needs forms.")
    private CaveValue chance = CaveValue.of(1);

    @RegistryListResource(IrisBiome.class)
    @Description("Cave biome that paints the pillars and the ground around them. Leave out to paint them like the rest of the room.")
    private String biome = "";

    @MinNumber(0)
    @MaxNumber(16)
    @Description("Blocks of floor and ceiling around a pillar that take its biome, 0 to 16.")
    private int ring = 2;

    public CavePillars() {
    }

    public CaveValue flare() {
        return flare;
    }

    /** Blocks over which the pillars change with height; empty for pillars that run straight. */
    public Optional<CaveValue> vertical() {
        return Optional.ofNullable(vertical);
    }

    /** The noise that places the pillars; empty where the pack wrote none. */
    public Optional<IrisGeneratorStyle> style() {
        return Optional.ofNullable(style);
    }

    public CaveValue spacing() {
        return spacing;
    }

    public CaveValue thickness() {
        return thickness;
    }

    /** The silhouettes the pillars pick from; empty for round columns placed by the pillar noise. */
    public List<CavePillarForm> forms() {
        return forms == null ? List.of() : forms;
    }

    public CaveValue chance() {
        return chance;
    }

    /** The cave biome that paints the pillars; empty where they take the room's. */
    public String biome() {
        return biome == null ? "" : biome;
    }

    public int ring() {
        return ring;
    }
}
