package art.arcane.iris.generation.stage;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.MatterCavern;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.junit.ClassRule;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class IrisCarveModifierInferenceIsolationTest {
    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    @Test
    @SuppressWarnings("unchecked")
    public void cavePaintingDoesNotMutateSharedBiomeInference() throws Exception {
        IrisBiome biome = new IrisBiome().setInferredType(InferredType.LAND);
        biome.getLayers().clear();
        biome.getCaveCeilingLayers().clear();

        Engine engine = mock(Engine.class);
        doReturn(mock(IrisData.class)).when(engine).getData();
        doReturn(mock(IrisDimension.class)).when(engine).getDimension();
        doReturn(mock(IrisComplex.class)).when(engine).getComplex();
        doReturn(IrisWorld.builder().minHeight(-256).maxHeight(512).build()).when(engine).getWorld();
        IrisCarveModifier modifier = mock(IrisCarveModifier.class, CALLS_REAL_METHODS);
        doReturn(engine).when(modifier).getEngine();

        Map<String, IrisBiome> customBiomes = new HashMap<>();
        customBiomes.put("shared", biome);
        CarveWallBuffer walls = new CarveWallBuffer(1);
        walls.put(0, 1, 0, new MatterCavern(true, "shared", (byte) 0));
        Method paintBoundaryZone = IrisCarveModifier.class.getDeclaredMethod(
                "paintBoundaryZone",
                Hunk.class,
                CaveTerrainSnapshot.class,
                CarveWallBuffer.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                int.class,
                IrisCarveModifier.CaveInputs.class,
                Long2ObjectOpenHashMap.class,
                Map.class,
                CaveLayerMemo.class
        );
        paintBoundaryZone.setAccessible(true);
        paintBoundaryZone.invoke(
                modifier,
                mock(Hunk.class),
                CaveTerrainSnapshot.capture(mock(MantleChunk.class), 0, 0),
                walls,
                0,
                0,
                0,
                0,
                1,
                1,
                new IrisCarveModifier.CaveInputs(engine),
                new Long2ObjectOpenHashMap<IrisBiome>(),
                customBiomes,
                new CaveLayerMemo()
        );

        IrisBiome fallback = new IrisBiome();
        ProceduralStream<IrisBiome> landStream = mock(ProceduralStream.class);
        doReturn(fallback).when(landStream).get(anyDouble(), anyDouble());
        IrisComplex complex = mock(IrisComplex.class, CALLS_REAL_METHODS);
        Field surfaceBiomeResolver = IrisComplex.class.getDeclaredField("surfaceBiomeResolver");
        surfaceBiomeResolver.setAccessible(true);
        Constructor<?> resolver = surfaceBiomeResolver.getType().getDeclaredConstructors()[0];
        resolver.setAccessible(true);
        surfaceBiomeResolver.set(complex, resolver.newInstance(landStream, null, null, null));
        IrisRegion region = mock(IrisRegion.class);
        doReturn(0D).when(region).getShoreHeight(anyDouble(), anyDouble());
        Method fixBiomeType = IrisComplex.class.getDeclaredMethod(
                "fixBiomeType",
                double.class,
                IrisBiome.class,
                IrisRegion.class,
                double.class,
                double.class,
                double.class
        );
        fixBiomeType.setAccessible(true);
        IrisBiome resolved = (IrisBiome) fixBiomeType.invoke(complex, 10D, biome, region, 0D, 0D, 0D);
        assertSame(biome, resolved);
        assertEquals(InferredType.LAND, biome.getInferredType());
    }
}
