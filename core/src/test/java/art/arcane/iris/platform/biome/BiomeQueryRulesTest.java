package art.arcane.iris.platform.biome;

import art.arcane.iris.generation.runtime.Engine;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class BiomeQueryRulesTest {
    private static Engine surfaceEngine(int minHeight) {
        Engine engine = mock(Engine.class);
        when(engine.getMinHeight()).thenReturn(minHeight);
        return engine;
    }

    @Test
    public void surfaceBiomeFastPathBeginsAboveTheCaveSwitch() {
        assertFalse(BiomeQueryRules.isGuaranteedSurfaceBiome(surfaceEngine(-256), -2));
        assertTrue(BiomeQueryRules.isGuaranteedSurfaceBiome(surfaceEngine(-256), -1));
        assertFalse(BiomeQueryRules.isGuaranteedSurfaceBiome(surfaceEngine(0), 10));
        assertTrue(BiomeQueryRules.isGuaranteedSurfaceBiome(surfaceEngine(0), 11));
    }

    @Test
    public void visibleCaveBiomeBeginsEightBlocksBelowTheSurface() {
        assertFalse(BiomeQueryRules.isUnderground(93, 100));
        assertTrue(BiomeQueryRules.isUnderground(92, 100));
        assertTrue(BiomeQueryRules.isUnderground(-20, 100));
    }

    @Test
    public void monumentBiomeCubeUsesSurfaceBiomesAtShiftedSeaLevel() {
        assertTrue(BiomeQueryRules.isMonumentSurfaceBiomeQuery(50, 29, -256, 306));
        assertFalse(BiomeQueryRules.isMonumentSurfaceBiomeQuery(51, 29, -256, 306));
        assertFalse(BiomeQueryRules.isMonumentSurfaceBiomeQuery(50, 28, -256, 306));
    }

    @Test
    public void strongholdRingSearchSamplesOneQuartColumnPerChunk() {
        assertEquals(4, BiomeQueryRules.horizontalBiomeSearchQuartStep(0, 112));
        assertEquals(1, BiomeQueryRules.horizontalBiomeSearchQuartStep(1, 112));
        assertEquals(1, BiomeQueryRules.horizontalBiomeSearchQuartStep(0, 111));
    }

    @Test
    public void temporaryNaturalBiomeAnswersAreNotMemoized() {
        Engine engine = mock(Engine.class);
        when(engine.answersFromNaturalTerrain(12, -8)).thenReturn(true);
        assertFalse(BiomeQueryRules.isBiomeCacheable(engine, 12, -8));
        when(engine.answersFromNaturalTerrain(12, -8)).thenReturn(false);
        assertTrue(BiomeQueryRules.isBiomeCacheable(engine, 12, -8));
    }
}
