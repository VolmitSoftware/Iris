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

import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.documentation.Description;

import java.util.Map;

@Description("A named number rolled once per variant. Any part value may use it as {\"param\": \"name\", \"times\": 0.5, \"plus\": 1}, so sizes that belong together stay in proportion. A structure placing this object may set it instead.")
public final class ProceduralParam {
    @Required
    @FreeText
    @Description("The name part values use. A structure sets width and depth to fit the plot, and a cave placement sets room to the free height.")
    private String name = "";

    @Description("The value, rolled once per variant when nothing else sets it.")
    private ProceduralValue value = ProceduralValue.constant(1);

    @Description("If true the value is a whole number, as sizes in blocks and numbered kinds are.")
    private boolean whole = false;

    public String name() {
        return name == null ? "" : name;
    }

    public ProceduralValue value() {
        return value == null ? ProceduralValue.constant(1) : value;
    }

    /** This param with the value another one has. */
    ProceduralParam valued(ProceduralParam other) {
        ProceduralParam valued = new ProceduralParam();
        valued.name = name;
        valued.value = other.value;
        valued.whole = whole;
        return valued;
    }

    /** What the param comes to: the number a host gave, or its value at a roll from 0 to 1 with the params before it filled in. */
    double drawn(Double given, Map<String, Double> earlier, double roll) {
        if (given != null) {
            return whole ? Math.round(given) : given;
        }
        ProceduralValue filled = value().with(earlier);
        return whole ? filled.rolledWhole(roll) : filled.rolled(roll);
    }
}
