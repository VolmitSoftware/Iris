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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

import java.util.Collections;
import java.util.List;

@Description("How time has worn the object down. Blocks fall away from the top and the open edges, whatever is left hanging drops, and part of it piles up as rubble.")
public final class ProceduralWear {
    @MinNumber(PackLimits.MIN_PROCEDURAL_DECAY)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_DECAY)
    @Description("How far gone it is, from 0 (intact) to 1 (only foundations). A structure placing this object may set it instead.")
    private ProceduralValue decay = ProceduralValue.constant(0);

    @LocalReference("materials[].role")
    @Description("Roles that never wear away by themselves, such as foundations. They still fall when nothing holds them up any more.")
    @ArrayType(type = String.class)
    private List<String> keep = List.of();

    @MinNumber(PackLimits.MIN_PROCEDURAL_RUBBLE)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_RUBBLE)
    @Description("The share of fallen blocks that lies around as rubble, from 0 to 1.")
    private ProceduralValue rubble = ProceduralValue.constant(0.3);

    @Description("What grows over the worn parts. Its chance is scaled by the decay. A spawner only goes where a floor or roof is left over it.")
    @ArrayType(type = ProceduralDecoration.class)
    private List<ProceduralDecoration> overgrowth = List.of();

    public ProceduralValue decay() {
        return decay == null ? ProceduralValue.constant(0) : decay;
    }

    public List<String> keep() {
        return keep == null ? List.of() : Collections.unmodifiableList(keep);
    }

    public ProceduralValue rubble() {
        return rubble == null ? ProceduralValue.constant(0.3) : rubble;
    }

    public List<ProceduralDecoration> overgrowth() {
        return overgrowth == null ? List.of() : Collections.unmodifiableList(overgrowth);
    }
}
