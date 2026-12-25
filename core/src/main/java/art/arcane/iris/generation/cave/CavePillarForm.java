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

package art.arcane.iris.generation.cave;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Setter;

import java.util.Optional;

/** One silhouette among the pillars of a cavern. Each pillar takes its own value of every range. */
@Setter
@Description("One silhouette among the pillars of a cavern. Each pillar picks its own value from every range; a style decides by place instead.")
public final class CavePillarForm {
    public static final int TALLEST_ROOM = 512;

    @Required
    @Description("The silhouette.")
    private CavePillarShape shape = CavePillarShape.COLUMN;

    @MinNumber(1)
    @MaxNumber(1000)
    @Description("How often this form is picked against the others that fit the room.")
    private int weight = 1;

    @MinNumber(1)
    @MaxNumber(64)
    @Description("Thickness in blocks, 1 to 64. Leave out to use the thickness of the pillars.")
    private CaveValue thickness;

    @MinNumber(0.2)
    @MaxNumber(8)
    @Description("Width at the floor against the middle, 0.2 to 8.")
    private CaveValue foot = CaveValue.of(1.6);

    @MinNumber(0.2)
    @MaxNumber(8)
    @Description("Width at the ceiling against the middle, 0.2 to 8.")
    private CaveValue head = CaveValue.of(1.5);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far the pillar leans, as a share of its height, 0 to 1.")
    private CaveValue lean = CaveValue.of(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How uneven the surface is, 0 to 1.")
    private CaveValue roughness = CaveValue.of(0.25);

    @MinNumber(2)
    @MaxNumber(TALLEST_ROOM)
    @Description("Lowest room, in blocks from floor to ceiling, this form stands in.")
    private int minHeight = 4;

    @MinNumber(2)
    @MaxNumber(TALLEST_ROOM)
    @Description("Highest room, in blocks from floor to ceiling, this form stands in.")
    private int maxHeight = TALLEST_ROOM;

    public CavePillarForm() {
    }

    public CavePillarShape shape() {
        return shape;
    }

    public int weight() {
        return weight;
    }

    public Optional<CaveValue> thickness() {
        return Optional.ofNullable(thickness);
    }

    public CaveValue foot() {
        return foot;
    }

    public CaveValue head() {
        return head;
    }

    public CaveValue lean() {
        return lean;
    }

    public CaveValue roughness() {
        return roughness;
    }

    public int minHeight() {
        return minHeight;
    }

    public int maxHeight() {
        return maxHeight;
    }
}
