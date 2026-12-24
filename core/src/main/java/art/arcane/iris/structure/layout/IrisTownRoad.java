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

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("town-road")
@Accessors(chain = true)
@NoArgsConstructor
@Description("What a road of a town is made of. It follows the land, bridges water and breaks up where the town is decayed.")
@Data
public class IrisTownRoad {
    @Description("What it is paved with.")
    private IrisMaterialPalette surface = new IrisMaterialPalette().qclear().qadd("minecraft:dirt_path").qadd("minecraft:gravel").qadd("minecraft:coarse_dirt");

    @MinNumber(PackLimits.MIN_TOWN_ROAD_WIDTH)
    @MaxNumber(PackLimits.MAX_TOWN_ROAD_WIDTH)
    @Description("How wide it is, in blocks.")
    private int width = 4;

    @Description("What it is made of where it climbs steeply. Stairs are turned up the slope. Unset keeps the surface.")
    private IrisMaterialPalette steps;

    @Description("What its bridges are made of.")
    private IrisMaterialPalette bridge = new IrisMaterialPalette().qclear().qadd("minecraft:spruce_planks");

    @Description("What stands along both sides of its bridges. Unset leaves them open.")
    private IrisMaterialPalette railing = new IrisMaterialPalette().qclear().qadd("minecraft:spruce_fence");
}
