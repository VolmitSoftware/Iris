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

import art.arcane.iris.generation.runtime.Engine;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class NativeFeatureGenerationPolicyTest {
    private static Engine engineWith(IrisDimension dimension) {
        Engine engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(dimension);
        return engine;
    }

    @Test
    public void theDimensionAnswersThroughItsControl() {
        IrisImportedFeatureControl control = new IrisImportedFeatureControl().setMods(false);

        assertSame(control, NativeFeatureGenerationPolicy.control(engineWith(new IrisDimension().setImportedFeatures(control))));
    }

    @Test
    public void missingEngineOrDimensionFailsLoudly() {
        assertTrue(assertThrows(NullPointerException.class,
                () -> NativeFeatureGenerationPolicy.control(null))
                .getMessage().contains("requires an engine"));
        assertTrue(assertThrows(NullPointerException.class,
                () -> NativeFeatureGenerationPolicy.control(engineWith(null)))
                .getMessage().contains("requires a bound dimension"));
    }

    @Test
    public void aNullBlockCountsAsAMissingOne() {
        IrisImportedFeatureControl control = NativeFeatureGenerationPolicy.control(engineWith(new IrisDimension().setImportedFeatures(null)));

        assertEquals(new IrisDimension().getImportedFeatures(), control);
        assertTrue(control.isMods());
        assertFalse(control.isEnabled());
    }

    /**
     * The generation-settings getter on both platforms maps a custom biome onto the owning Iris biome's
     * vanilla derivative key. This is that resolution rule, which is what decides whose features an Iris
     * custom biome inherits.
     */
    @Test
    public void customBiomeSettingsFollowTheVanillaDerivativeKey() {
        IrisBiome derivativeOnly = new IrisBiome();
        derivativeOnly.setDerivative("minecraft:plains");
        assertEquals("minecraft:plains", derivativeOnly.getVanillaDerivativeKey());

        IrisBiome overridden = new IrisBiome();
        overridden.setDerivative("minecraft:plains");
        overridden.setVanillaDerivative("minecraft:desert");
        assertEquals("minecraft:desert", overridden.getVanillaDerivativeKey());

        IrisBiome unnamespaced = new IrisBiome();
        unnamespaced.setDerivative("forest");
        assertEquals("minecraft:forest", unnamespaced.getVanillaDerivativeKey());

        IrisBiome modded = new IrisBiome();
        modded.setDerivative("somemod:alien_waste");
        assertEquals("somemod:alien_waste", modded.getVanillaDerivativeKey());
    }
}
