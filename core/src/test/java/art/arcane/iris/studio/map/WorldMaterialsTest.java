package art.arcane.iris.studio.map;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class WorldMaterialsTest {
    private static IrisPlatform previous;

    @BeforeClass
    public static void bindVanillaPlatform() {
        previous = IrisPlatforms.getOrNull();
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.minecraftVersion()).thenReturn("26.4.1");
        // Real Mojang downloads, cached between test runs.
        when(platform.dataFolder()).thenReturn(new File("build/mojang-test-data"));
        IrisPlatforms.unbind();
        IrisPlatforms.bind(platform);
        BlockTextures.reset();
        SurfaceAtlas.reset();
    }

    @AfterClass
    public static void restorePlatform() {
        BlockTextures.reset();
        SurfaceAtlas.reset();
        IrisPlatforms.unbind();
        if (previous != null) {
            IrisPlatforms.bind(previous);
        }
    }

    @Test
    public void blockViewUsesTheBiomeSurfaceSubsoilAndRockAndResolvesFaceTextures() {
        var engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        when(engine.getData()).thenReturn(null);
        when(engine.getPackRuntime()).thenReturn(null);
        var complex = engine.getComplex();
        var biome = mock(IrisBiome.class);
        var top = block("oak_log");
        var rock = block("stone");
        var sand = block("sand");
        when(complex.getTrueBiomeStream().get(-1, 5)).thenReturn(biome);
        when(complex.getHeightStream().getDouble(-1, 5)).thenReturn(110D);
        when(complex.getRockStream().get(-1, 5)).thenReturn(rock);
        when(biome.generateLayers(any(), eq(-1D), eq(5D), any(), eq(4), eq(110), any(), same(complex)))
                .thenReturn(new KList<>(top, sand));
        var sample = new TerrainSampling(new WorldColumns(engine, WorldColoring.BLOCKS), 0, 200, Double.NaN);
        var terrain = NoiseTerrain.sample(sample, new TerrainGrid(-1, 5, 1, 1, 1));
        var materials = terrain.materials();
        assertEquals("minecraft:oak_log", materials.at(0, 0).key());
        assertEquals("minecraft:sand", materials.at(0, 1).key());
        assertEquals("minecraft:stone", materials.at(0, 20).key());
        var log = materials.at(0, 0);
        assertNotEquals(log.pixel(true, 0, 0, false), log.pixel(false, 0, 0, false));
        assertEquals(terrain.color(0, 0), log.average());
    }

    @Test
    public void grassFringeLeavesTheDirtFaceVisibleAtTheBottom() {
        var grass = SurfaceAtlas.shared().material(block("grass_block"));
        var base = BlockTextures.shared().join().faceTexture(BlockTextures.BlockStateId.parse("minecraft:grass_block"),
                "minecraft:block/grass_block_side", -1).orElseThrow();
        assertEquals(base.texelAt(0.5, 0.99), grass.pixel(false, 0.5, 0.99, true));
    }

    private static NativeBlockState block(String name) {
        var block = mock(NativeBlockState.class);
        when(block.key()).thenReturn("minecraft:" + name);
        return block;
    }
}
