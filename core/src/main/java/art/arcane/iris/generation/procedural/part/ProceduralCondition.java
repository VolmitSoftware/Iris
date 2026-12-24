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

import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.volmlib.util.documentation.Description;

@Description("When something is there. Everything that is set has to hold.")
public final class ProceduralCondition {
    @LocalReference("params[].name")
    @Description("The param whose value is checked against min and max.")
    private String param = "";

    @Description("The lowest value of the param, included.")
    private Double min;

    @Description("The highest value of the param, included.")
    private Double max;

    @LocalReference("themes[].name")
    @Description("The theme that has to be drawn.")
    private String theme = "";

    @Description("How worn the object has to be, from 0 (intact) to 1 (only foundations). A \"from\" of 0.3 is only met by ruins.")
    private ProceduralSpan decay;

    public String param() {
        return param == null ? "" : param;
    }

    public double min() {
        return min == null ? Double.NEGATIVE_INFINITY : min;
    }

    public double max() {
        return max == null ? Double.POSITIVE_INFINITY : max;
    }

    public String theme() {
        return theme == null ? "" : theme;
    }

    /** Whether the theme and the wear are what it asks for. */
    public boolean suits(ProceduralTheme drawn, double worn) {
        return (theme().isBlank() || drawn != null && drawn.name().equals(theme())) && allows(worn);
    }

    boolean allows(double worn) {
        return decay == null || decay.contains(worn);
    }
}
