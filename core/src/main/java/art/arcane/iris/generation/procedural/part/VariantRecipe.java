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

import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.generation.procedural.ProceduralInputs;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * A recipe as one variant grows it: the numbers its params came to, the theme it drew and its settings with both filled in.
 *
 * @param definition the recipe with every param replaced by its number
 * @param outline    the outline of {@code definition}, with the ids and paths of the recipe it was made from
 * @param theme      null when nothing gave one
 * @param decay      how worn it is, from 0 to 1
 */
record VariantRecipe(ProceduralObject definition, PartOutline outline, Map<String, Double> params, ProceduralTheme theme,
                     double decay, VariantRolls rolls, NoiseRuntime noise) implements VariantLook {
    private static final long PARAM_SLOT_SALT = 30011L;
    private static final long THEME_SLOT = 20011L;
    private static final long CHOICE_SLOT_SALT = 10007L;
    private static final long DECAY_SLOT = 40009L;

    /** @param withParams gives the recipe with the numbers filled in, and its outline */
    static VariantRecipe draw(ProceduralObject recipe, PartOutline outline, ProceduralInputs inputs, VariantRolls rolls, NoiseRuntime noise,
                              Function<Map<String, Double>, ProceduralObject> withParams) {
        ProceduralTheme theme = theme(recipe, inputs, rolls);
        Map<String, Double> params = new LinkedHashMap<>();
        for (ProceduralParam param : recipe.params()) {
            ProceduralParam themed = theme == null ? param
                    : theme.params().stream().filter(set -> set != null && set.name().equals(param.name())).findFirst().map(param::valued).orElse(param);
            params.put(param.name(), themed.drawn(inputs.params().get(param.name()), params, rolls, PARAM_SLOT_SALT + param.name().hashCode()));
        }
        ProceduralObject definition = params.isEmpty() ? recipe : withParams.apply(params);
        theme = theme(definition, inputs, rolls);
        ProceduralWear wear = definition.wear();
        double decay = inputs.decay().orElseGet(() -> wear == null ? 0 : wear.decay().rolled(rolls.roll(DECAY_SLOT)));
        return new VariantRecipe(definition, definition == recipe ? outline : PartOutline.of(definition), params, theme,
                Math.clamp(decay, 0, 1), rolls, noise);
    }

    private static ProceduralTheme theme(ProceduralObject recipe, ProceduralInputs inputs, VariantRolls rolls) {
        return inputs.theme() != null ? inputs.theme() : drawn(recipe.themes(), ProceduralTheme::weight, rolls.roll(THEME_SLOT));
    }

    /**
     * The recipe's materials, with those the theme has for the same roles in their place. A recipe with built parts also
     * takes the theme's materials for building roles it has none for.
     */
    List<ProceduralMaterial> materials() {
        if (theme == null) {
            return definition.materials();
        }
        List<ProceduralMaterial> themed = new ArrayList<>();
        for (ProceduralMaterial material : definition.materials()) {
            themed.add(theme.materials().stream().filter(replacement -> replacement != null && replacement.role().equals(material.themeRole()))
                    .findFirst().map(replacement -> replacement.as(material.role())).orElse(material));
        }
        if (definition.hasBuiltParts()) {
            Set<String> written = definition.materials().stream().map(ProceduralMaterial::role).collect(Collectors.toSet());
            theme.materials().stream().filter(added -> added != null && BuildRole.of(added.role()) != null && !written.contains(added.role()))
                    .forEach(themed::add);
        }
        return themed;
    }

    @Override
    public boolean holds(ProceduralCondition condition) {
        if (condition == null) {
            return true;
        }
        if (!suits(condition)) {
            return false;
        }
        if (condition.param().isBlank()) {
            return true;
        }
        Double value = params.get(condition.param());
        if (value == null) {
            throw new IllegalArgumentException("Unknown param " + condition.param());
        }
        return value >= condition.min() && value <= condition.max();
    }

    double choiceRoll(int partId, int salt) {
        return rolls.pick(CHOICE_SLOT_SALT + partId + 65537L * salt);
    }

    /** The option a roll from 0 to 1 lands on, each taking a share of it by weight; null when there are none. */
    static <T> T drawn(List<T> options, ToIntFunction<T> weight, double roll) {
        long total = 0;
        for (T option : options) {
            total += weight.applyAsInt(option);
        }
        double left = roll * total;
        for (T option : options) {
            left -= weight.applyAsInt(option);
            if (left < 0) {
                return option;
            }
        }
        return options.isEmpty() ? null : options.getLast();
    }
}
