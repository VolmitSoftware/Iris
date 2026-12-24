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

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.documentation.Description;

import java.util.Collections;
import java.util.List;

@Snippet("procedural-theme")
@Description("Materials that go together. One theme is drawn per variant, and its materials replace the object's materials of the same roles. A structure may give every building in it the same theme.")
public final class ProceduralTheme {
    @FreeText
    @Description("A name conditions can check for.")
    private String name = "";

    @MinNumber(Weighted.MIN_WEIGHT)
    @MaxNumber(Weighted.MAX_WEIGHT)
    @Description("How often this theme is drawn compared to the others.")
    private int weight = 1;

    @Required
    @Description("The materials, one per role.")
    @ArrayType(type = ProceduralMaterial.class, min = 1)
    private List<ProceduralMaterial> materials = List.of();

    @Description("Values the theme gives to params of the object, such as one that picks the kind of roof. A param the object does not have is left out, and one the structure sets stays as set.")
    @ArrayType(type = ProceduralParam.class)
    private List<ProceduralParam> params = List.of();

    public String name() {
        return name == null ? "" : name;
    }

    public int weight() {
        return Math.max(1, weight);
    }

    public List<ProceduralParam> params() {
        return params == null ? List.of() : Collections.unmodifiableList(params);
    }

    public List<ProceduralMaterial> materials() {
        return materials == null ? List.of() : Collections.unmodifiableList(materials);
    }
}
