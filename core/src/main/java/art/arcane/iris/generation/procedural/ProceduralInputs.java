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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.procedural.part.ProceduralTheme;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * What a host decides about a recipe it bakes for one spot, instead of taking a pooled variant: values for the recipe's
 * params, a theme that replaces the materials of the roles it names, and how decayed it is.
 *
 * @param params the values by param name; a recipe ignores names it does not declare
 * @param theme  null leaves the recipe's own themes
 * @param decay  empty leaves the recipe's own decay
 */
public record ProceduralInputs(Map<String, Double> params, ProceduralTheme theme, OptionalDouble decay) {
    /** Sizes of the plot a building has to fit, in blocks, with the entrance on the {@code width} side. */
    public static final String WIDTH = "width";
    public static final String DEPTH = "depth";
    /** Free height from the floor to the ceiling of the cave an object is placed in, in blocks. */
    public static final String ROOM = "room";

    public static final ProceduralInputs NONE = new ProceduralInputs(Map.of(), null, OptionalDouble.empty());

    public ProceduralInputs {
        params = Map.copyOf(params);
    }

    /** These inputs with a param set, replacing the value it had. */
    public ProceduralInputs with(String param, double value) {
        Map<String, Double> changed = new HashMap<>(params);
        changed.put(param, value);
        return new ProceduralInputs(changed, theme, decay);
    }

    public boolean isEmpty() {
        return params.isEmpty() && theme == null && decay.isEmpty();
    }
}
