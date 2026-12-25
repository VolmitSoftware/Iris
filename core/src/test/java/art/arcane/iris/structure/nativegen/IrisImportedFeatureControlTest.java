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

import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class IrisImportedFeatureControlTest {
    private static final int ORES = IrisDecorationStep.UNDERGROUND_ORES.ordinal();
    private static final int PLANTS = IrisDecorationStep.VEGETAL_DECORATION.ordinal();
    private static final int LATER_STEP = IrisDecorationStep.values().length;

    private static KList<String> keys(String... values) {
        KList<String> list = new KList<>();
        for (String value : values) {
            list.add(value);
        }
        return list;
    }

    private static KList<IrisDecorationStep> steps(IrisDecorationStep... values) {
        KList<IrisDecorationStep> list = new KList<>();
        for (IrisDecorationStep value : values) {
            list.add(value);
        }
        return list;
    }

    @Test
    public void modFeaturesGenerateByDefaultAndVanillaOnesDoNot() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl();

        assertTrue(control.shouldGenerateFeatures());
        assertTrue(control.shouldGenerate("examplemod:ore_tin", ORES));
        assertTrue(control.shouldGenerate("examplemod:trees_ash", PLANTS));
        assertFalse(control.shouldGenerate("minecraft:ore_diamond", ORES));
    }

    @Test
    public void bothOffWantsNoFeatures() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl().setMods(false);

        assertFalse(control.shouldGenerateFeatures());
        assertFalse(control.shouldGenerate("examplemod:ore_tin", ORES));
        assertFalse(control.shouldGenerate("minecraft:ore_diamond", ORES));
        assertFalse(control.shouldGenerate(null, ORES));
    }

    @Test
    public void vanillaAloneLeavesModsOut() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl().setEnabled(true).setMods(false);

        for (IrisDecorationStep step : IrisDecorationStep.values()) {
            assertTrue(step.name(), control.shouldGenerate("minecraft:ore_diamond", step.ordinal()));
        }
        assertFalse(control.shouldGenerate("examplemod:ore_tin", ORES));
    }

    @Test
    public void stepsSpeakForVanillaFeaturesOnly() {
        IrisImportedFeatureControl listed = new IrisImportedFeatureControl().setEnabled(true)
                .setSteps(steps(IrisDecorationStep.UNDERGROUND_ORES));
        IrisImportedFeatureControl denied = new IrisImportedFeatureControl().setEnabled(true)
                .setSteps(steps(IrisDecorationStep.UNDERGROUND_ORES, IrisDecorationStep.VEGETAL_DECORATION))
                .setDisabledSteps(steps(IrisDecorationStep.VEGETAL_DECORATION));

        for (IrisImportedFeatureControl control : new IrisImportedFeatureControl[]{listed, denied}) {
            assertTrue(control.shouldGenerate("minecraft:ore_diamond", ORES));
            assertFalse(control.shouldGenerate("minecraft:trees_plains", PLANTS));
            assertTrue(control.shouldGenerate("examplemod:trees_ash", PLANTS));
        }
    }

    @Test
    public void aStepWithoutANameRunsUnlessThePackListsItsSteps() {
        IrisImportedFeatureControl open = new IrisImportedFeatureControl().setEnabled(true);
        IrisImportedFeatureControl listed = new IrisImportedFeatureControl().setEnabled(true)
                .setSteps(steps(IrisDecorationStep.UNDERGROUND_ORES));

        assertTrue(open.shouldGenerate("minecraft:later", LATER_STEP));
        assertFalse(listed.shouldGenerate("minecraft:later", LATER_STEP));
        assertTrue(listed.shouldGenerate("examplemod:later", LATER_STEP));
    }

    @Test
    public void disabledStopsFamiliesOfVanillaAndMods() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl().setEnabled(true)
                .setDisabled(keys("minecraft:ore", "examplemod:"));

        assertFalse(control.shouldGenerate("minecraft:ore_diamond", ORES));
        assertFalse(control.shouldGenerate("minecraft:ore", ORES));
        assertFalse(control.shouldGenerate("minecraft:ore/deep", ORES));
        assertTrue(control.shouldGenerate("minecraft:orebody", ORES));
        assertFalse(control.shouldGenerate("examplemod:trees_ash", PLANTS));
        assertTrue(control.shouldGenerate("othermod:ore_diamond", ORES));
    }

    @Test
    public void disabledExactStopsTheFullNameOnly() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl()
                .setDisabledExact(keys(" ExampleMod:Ore_Tin "));

        assertFalse(control.shouldGenerate("examplemod:ore_tin", ORES));
        assertTrue(control.shouldGenerate("examplemod:ore_tin_large", ORES));
        assertTrue(control.shouldGenerate("examplemod:ore_tin/deep", ORES));
    }

    @Test
    public void aFeatureWithoutANameBelongsToTheMods() {
        assertTrue(new IrisImportedFeatureControl().shouldGenerate(null, ORES));
        assertFalse(new IrisImportedFeatureControl().setEnabled(true).setMods(false).shouldGenerate(null, ORES));
    }

    @Test
    public void vanillaFeaturesLeaveTheOrderWhileTheyAreOff() {
        IrisImportedFeatureControl mods = new IrisImportedFeatureControl();
        IrisImportedFeatureControl both = new IrisImportedFeatureControl().setEnabled(true);

        assertTrue(mods.narrowsBiomes());
        assertFalse(mods.shouldGenerateInBiome("minecraft:forest", Set.of(), "minecraft:trees_plains"));
        assertTrue(mods.shouldGenerateInBiome("minecraft:forest", Set.of(), "examplemod:trees_ash"));
        assertFalse(both.narrowsBiomes());
        assertTrue(both.shouldGenerateInBiome("minecraft:forest", Set.of(), "minecraft:trees_plains"));
    }

    @Test
    public void nullListsFailLoudlyNamingTheField() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl().setEnabled(true);

        assertNamed("importedFeatures.disabled ", control.setDisabled(null));
        assertNamed("importedFeatures.disabledExact", control.setDisabled(new KList<>()).setDisabledExact(null));
        assertNamed("importedFeatures.steps", control.setDisabledExact(new KList<>()).setSteps(null));
        assertNamed("importedFeatures.disabledSteps", control.setSteps(new KList<>()).setDisabledSteps(null));
    }

    private static void assertNamed(String field, IrisImportedFeatureControl control) {
        assertTrue(field, assertThrows(NullPointerException.class,
                () -> control.shouldGenerate("minecraft:ore_diamond", ORES)).getMessage().contains(field));
    }

    @Test
    public void biomeRulesDenyFeaturesOnlyInMatchingBiomes() {
        IrisImportedFeatureBiomeRule rule = new IrisImportedFeatureBiomeRule()
                .setBiomes(keys("minecraft:"))
                .setDisabledExact(keys("terralith:trees/oak"))
                .setDisabled(keys("terralith:bush"));
        IrisImportedFeatureControl control = new IrisImportedFeatureControl()
                .setEnabled(true)
                .setBiomeRules(new KList<>(rule));

        assertTrue(control.narrowsBiomes());
        assertFalse(control.shouldGenerateInBiome("minecraft:forest", Set.of(), "terralith:trees/oak"));
        assertFalse(control.shouldGenerateInBiome("minecraft:forest", Set.of(), "terralith:bush/small"));
        assertTrue(control.shouldGenerateInBiome("minecraft:forest", Set.of(), "terralith:trees/oak_large"));
        assertTrue(control.shouldGenerateInBiome("minecraft:forest", Set.of(), "terralith:flowers/lavender"));
        assertTrue(control.shouldGenerateInBiome("terralith:lavender_forest", Set.of(), "terralith:trees/oak"));
        assertTrue(control.shouldGenerate("terralith:trees/oak", PLANTS));
    }

    @Test
    public void biomeRulesMatchExactKeysAndTags() {
        IrisImportedFeatureBiomeRule rule = new IrisImportedFeatureBiomeRule()
                .setBiomes(keys("minecraft:forest", "#minecraft:is_taiga"))
                .setDisabledExact(keys("terralith:trees/oak"));
        IrisImportedFeatureControl control = new IrisImportedFeatureControl()
                .setEnabled(true)
                .setBiomeRules(new KList<>(rule));

        assertFalse(control.shouldGenerateInBiome("minecraft:forest", Set.of(), "terralith:trees/oak"));
        assertTrue(control.shouldGenerateInBiome("minecraft:forest_hills", Set.of(), "terralith:trees/oak"));
        assertFalse(control.shouldGenerateInBiome("minecraft:taiga", Set.of("minecraft:is_taiga"), "terralith:trees/oak"));
        assertTrue(control.shouldGenerateInBiome("minecraft:plains", Set.of("minecraft:is_overworld"), "terralith:trees/oak"));
    }

    @Test
    public void decorationStepOrdinalsMatchTheVanillaTable() {
        // Verified against MC 26.2 GenerationStep.Decoration. The platform converts by ordinal, so a drift
        // here silently mislabels every step gate.
        String[] expected = {
                "raw_generation", "lakes", "local_modifications", "underground_structures",
                "surface_structures", "strongholds", "underground_ores", "underground_decoration",
                "fluid_springs", "vegetal_decoration", "top_layer_modification"
        };

        assertEquals(expected.length, IrisDecorationStep.values().length);
        for (int ordinal = 0; ordinal < expected.length; ordinal++) {
            IrisDecorationStep step = IrisDecorationStep.byOrdinal(ordinal);
            assertEquals(expected[ordinal], step.getSerializedName());
            assertEquals(ordinal, step.ordinal());
        }
        assertEquals(null, IrisDecorationStep.byOrdinal(expected.length));
        assertEquals(null, IrisDecorationStep.byOrdinal(-1));
    }
}
