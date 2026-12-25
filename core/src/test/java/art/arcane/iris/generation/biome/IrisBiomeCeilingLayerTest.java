package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class IrisBiomeCeilingLayerTest {
    private static final PackRuntime RUNTIME = PackRuntime.standalone(null);

    @Test
    public void emitsEveryCeilingLayerWithoutSurfaceLayers() {
        NativeBlockState first = mock(NativeBlockState.class);
        NativeBlockState second = mock(NativeBlockState.class);
        NativeBlockState third = mock(NativeBlockState.class);
        IrisBiome biome = new IrisBiome().setLayers(new KList<>()).setCaveCeilingLayers(
                new KList<>(layer(first, 2), layer(second, 1), layer(third, 2)));

        KList<NativeBlockState> result = biome.generateCeilingLayers(
                new IrisDimension(), 13, -27, new RNG(1), 8, 64, RUNTIME, null);

        assertEquals(List.of(first, first, second, third, third), result);
    }

    @Test
    public void ceilingThicknessDoesNotDependOnSurfaceDefinitionOrWarmOrder() {
        IrisBiome first = variableBiome(1, 1);
        IrisBiome second = variableBiome(7, 31);
        RNG rng = new RNG(37);
        RUNTIME.biome(second).layerHeights(rng.getSeed());
        for (int x = -200; x <= 200; x += 7) {
            KList<NativeBlockState> firstCeiling = first.generateCeilingLayers(
                    new IrisDimension(), x, -x, rng, 100, 120, RUNTIME, null);
            KList<NativeBlockState> secondCeiling = second.generateCeilingLayers(
                    new IrisDimension(), x, -x, rng, 100, 120, RUNTIME, null);
            assertEquals(firstCeiling.size(), secondCeiling.size());
        }
        RUNTIME.biome(first).layerHeights(rng.getSeed());
        assertNotSame(RUNTIME.biome(first).layerHeights(rng.getSeed()).get(0),
                RUNTIME.biome(first).ceilingLayerHeights(rng.getSeed()).get(0));
    }

    @Test
    public void capsCeilingLayersAtAvailableDepth() {
        NativeBlockState first = mock(NativeBlockState.class);
        NativeBlockState second = mock(NativeBlockState.class);
        IrisBiome biome = new IrisBiome().setCaveCeilingLayers(new KList<>(layer(first, 2), layer(second, 3)));
        assertEquals(List.of(first, first, second), biome.generateCeilingLayers(
                new IrisDimension(), 0, 0, new RNG(1), 3, 64, RUNTIME, null));
        assertTrue(biome.generateCeilingLayers(
                new IrisDimension(), 0, 0, new RNG(1), 0, 64, RUNTIME, null).isEmpty());
    }

    @Test
    public void omittedCeilingLayersLeaveCavesUnchanged() {
        assertTrue(new IrisBiome().getCaveCeilingLayers().isEmpty());
    }

    static IrisBiomePaletteLayer layer(NativeBlockState block, int thickness) {
        IrisBiomePaletteLayer layer = new IrisBiomePaletteLayer().setMinHeight(thickness).setMaxHeight(thickness);
        layer.getBlockData().aquire(() -> new KList<>(block));
        return layer;
    }

    private static IrisBiome variableBiome(int surfaceMinimum, int surfaceMaximum) {
        NativeBlockState block = mock(NativeBlockState.class);
        return new IrisBiome()
                .setLayers(new KList<>(layer(block, surfaceMinimum).setMaxHeight(surfaceMaximum)))
                .setCaveCeilingLayers(new KList<>(layer(block, 1).setMaxHeight(9)));
    }
}
