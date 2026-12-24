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

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.documentation.Description;

@Description("One of the alternatives a part chooses from.")
public final class ProceduralChoice {
    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often this alternative is chosen compared to the others.")
    private int weight = 1;

    @Required
    @Description("The part that grows when this alternative is chosen, where the choosing part sits. Without shapes or children it leaves the spot empty.")
    private ProceduralPart part;

    public int weight() {
        return Math.max(1, weight);
    }

    public ProceduralPart part() {
        return part;
    }
}
