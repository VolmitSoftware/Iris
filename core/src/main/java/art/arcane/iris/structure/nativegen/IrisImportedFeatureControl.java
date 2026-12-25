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

package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.decoration.IrisDecorationStep;
import art.arcane.volmlib.nativelib.terrain.feature.NativeImportedFeatureControl;

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.collection.KList;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Features that Minecraft, mods and datapacks place in their biomes: ores, trees, plants, springs, geodes and the like. Features of mods and datapacks generate by default, those of Minecraft only when 'enabled' is on. A custom biome takes the features of its vanilla derivative. Carvers never run.")
@Data
public class IrisImportedFeatureControl implements NativeImportedFeatureControl {
    private static final String VANILLA = "minecraft:";

    @Description("Generates the features of Minecraft. 'steps' and 'disabledSteps' narrow them down.")
    private boolean enabled = false;

    @Description("Generates the features of mods and datapacks, in every step.")
    private boolean mods = true;

    @ArrayType(type = String.class, min = 1)
    @RegistryKey(value = "worldgen/placed_feature", prefixes = true, shortNames = false)
    @Description("Features that do not generate. The start of a name counts for all of them: 'minecraft:ore' stops every ore of Minecraft, 'examplemod:' everything of that mod.")
    private KList<String> disabled = new KList<>();

    @ArrayType(type = String.class, min = 1)
    @RegistryKey(value = "worldgen/placed_feature", shortNames = false)
    @Description("Features that do not generate, by their full names. 'minecraft:ore_iron' leaves 'minecraft:ore_iron_small' alone.")
    private KList<String> disabledExact = new KList<>();

    @ArrayType(type = IrisImportedFeatureBiomeRule.class, min = 1)
    @Description("Features that do not generate in some biomes. This can stop a mod tree in the forests of Minecraft and keep it in the biomes of the mod.")
    private KList<IrisImportedFeatureBiomeRule> biomeRules = new KList<>();

    @ArrayType(type = IrisDecorationStep.class, min = 1)
    @Description("The steps in which features of Minecraft generate. Empty means all. Only UNDERGROUND_ORES brings the ores without the plants.")
    private KList<IrisDecorationStep> steps = new KList<>();

    @ArrayType(type = IrisDecorationStep.class, min = 1)
    @Description("Steps in which no feature of Minecraft generates, even when 'steps' lists them.")
    private KList<IrisDecorationStep> disabledSteps = new KList<>();

    @Override
    public boolean shouldGenerateFeatures() {
        return enabled || mods;
    }

    @Override
    public boolean shouldGenerate(String featureKey, int step) {
        if (featureKey == null) {
            return mods;
        }
        String key = featureKey.trim().toLowerCase(Locale.ROOT);
        return (isVanilla(key) ? enabled && runsStep(IrisDecorationStep.byOrdinal(step)) : mods) && !denies(key);
    }

    /** A step of a newer Minecraft has no name here. It runs unless the pack lists the steps it wants. */
    private boolean runsStep(IrisDecorationStep step) {
        KList<IrisDecorationStep> allowed = Objects.requireNonNull(steps, "importedFeatures.steps must not be null");
        KList<IrisDecorationStep> denied = Objects.requireNonNull(disabledSteps, "importedFeatures.disabledSteps must not be null");
        return (allowed.isEmpty() || allowed.contains(step)) && !denied.contains(step);
    }

    private boolean denies(String key) {
        for (String entry : Objects.requireNonNull(disabled, "importedFeatures.disabled must not be null")) {
            if (IrisImportedStructureControl.matchesKey(entry, key)) {
                return true;
            }
        }
        for (String entry : Objects.requireNonNull(disabledExact, "importedFeatures.disabledExact must not be null")) {
            if (entry != null && entry.trim().toLowerCase(Locale.ROOT).equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Without vanilla features they also leave the order, so they cannot be part of an order cycle. */
    @Override
    public boolean narrowsBiomes() {
        return !enabled || (biomeRules != null && !biomeRules.isEmpty());
    }

    @Override
    public boolean shouldGenerateInBiome(String biomeKey, Set<String> biomeTags, String featureKey) {
        if (!enabled && isVanilla(featureKey)) {
            return false;
        }
        for (IrisImportedFeatureBiomeRule rule : Objects.requireNonNull(
                biomeRules, "importedFeatures.biomeRules must not be null")) {
            if (rule != null && rule.appliesTo(biomeKey, biomeTags) && rule.denies(featureKey)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isVanilla(String key) {
        return key.startsWith(VANILLA);
    }
}
