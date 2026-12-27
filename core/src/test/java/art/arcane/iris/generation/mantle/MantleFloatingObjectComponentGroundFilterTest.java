package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.FloatingIslandSamples;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.biome.PaletteLayerRuntime;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.value.OverrideMode;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Drives island object placement through generateLayer with the real island terrain and column painter. */
public class MantleFloatingObjectComponentGroundFilterTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private static final int BASE_Y = 100;
    private static final int THICKNESS = 10;
    private static final String TREE = "test/tree";

    private NativeBlockState grass;
    private NativeBlockState stone;
    private IrisFloatingChildBiomes entry;
    private IrisBiome parent;
    private FloatingIslandSample sample;
    private MantleWriter writer;

    @Before
    @SuppressWarnings("unchecked")
    public void createIsland() {
        grass = state("minecraft:grass_block");
        stone = state("minecraft:stone");
        entry = new IrisFloatingChildBiomes().setBiome("");
        parent = new IrisBiome().setLayers(new KList<>(layer(grass), layer(stone)))
                .setFloatingChildBiomes(new KList<>(entry));
        boolean[] mask = new boolean[THICKNESS];
        Arrays.fill(mask, true);
        sample = FloatingIslandSamples.of(entry, BASE_Y, mask);
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.getWorldHeight()).thenReturn(256);
        writer = mock(MantleWriter.class);
        when(writer.getMantle()).thenReturn(mantle);
        doAnswer(call -> {
            call.<Runnable>getArgument(2).run();
            return null;
        }).when(writer).withChunkFence(anyInt(), anyInt(), any(Runnable.class));
    }

    @Test
    public void reportedFilterRejectsExtraObjectsOnGrassIsland() {
        IrisObjectPlacement placement = placement();
        placement.setGroundWhitelist(new KList<>("minecraft:bedrock"));
        placement.setGroundBlacklist(new KList<>("minecraft:grass_block"));
        entry.setExtraObjects(new KList<>(placement));

        generate();

        verify(writer, never()).setData(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
    }

    @Test
    public void grassWhitelistWritesExtraObjectsOnGrassIsland() {
        IrisObjectPlacement placement = placement();
        placement.setGroundWhitelist(new KList<>("minecraft:grass_block"));
        entry.setExtraObjects(new KList<>(placement));

        generate();

        verify(writer, atLeastOnce()).setData(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
    }

    @Test
    public void undersideObjectsFilterAgainstTheIslandUnderside() {
        IrisObjectPlacement placement = placement();
        placement.setGroundWhitelist(new KList<>("minecraft:grass_block"));
        entry.setBottomObjectMode(OverrideMode.REPLACE).setBottomObjectOverrides(new KList<>(placement));

        generate();

        verify(writer, never()).setData(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
    }

    @Test
    public void undersideObjectsPlaceUnderAListedUnderside() {
        IrisObjectPlacement placement = placement();
        placement.setGroundWhitelist(new KList<>("minecraft:stone"));
        entry.setBottomObjectMode(OverrideMode.REPLACE).setBottomObjectOverrides(new KList<>(placement));

        generate();

        verify(writer, atLeastOnce()).setData(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
    }

    @SuppressWarnings("unchecked")
    private void generate() {
        IrisData data = MockPackData.create();
        ResourceLoader<IrisObject> objects = mock(ResourceLoader.class);
        when(objects.load(TREE)).thenReturn(tree());
        when(data.getObjectLoader()).thenReturn(objects);
        when(data.getCompatReport()).thenReturn(mock(PackCompatReport.class));

        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.isUseMantle()).thenReturn(true);
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>(parent));
        when(dimension.getAllObjectScaleFactor()).thenReturn(1D);

        IrisComplex complex = mock(IrisComplex.class);
        when(complex.getData()).thenReturn(data);
        when(complex.hasFloatingIslands(anyInt(), anyInt())).thenReturn(true);
        when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
        when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
        when(complex.allowsNewDiscreteContentAt(anyInt(), anyInt())).thenReturn(true);
        when(complex.getWaterRoleStream()).thenReturn(ProceduralStream.of((x, z) -> WaterRole.NONE,
                Interpolated.of(value -> 0D, value -> WaterRole.NONE)));

        Engine engine = mock(Engine.class);
        EngineMantle engineMantle = mock(EngineMantle.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(writer.getEngine()).thenReturn(engine);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getHeight()).thenReturn(256);
        when(engine.getSeedManager()).thenReturn(mock(SeedManager.class));
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engine.getData()).thenReturn(data);
        when(engine.getPackRuntime()).thenReturn(PackRuntime.forEngine(engine, data));
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getData()).thenReturn(data);
        when(engineMantle.getComplex()).thenReturn(complex);

        FloatingIslandBoundarySampler boundary = new FloatingIslandBoundarySampler((x, z) -> parent);
        ChunkContext context = mock(ChunkContext.class);
        when(context.getComplex()).thenReturn(complex);
        when(context.getFloatingIslandBoundarySampler()).thenReturn(boundary);

        MantleFloatingObjectComponent component = new MantleFloatingObjectComponent(engineMantle);
        assertTrue(component.getRadius() > 0);
        try (MockedStatic<FloatingIslandSample> sampling = mockStatic(FloatingIslandSample.class)) {
            sampling.when(() -> FloatingIslandSample.sample(eq(parent), anyInt(), anyInt(), anyInt(), anyLong(),
                    any(PackRuntime.class), eq(boundary))).thenAnswer(call -> {
                int x = call.getArgument(1);
                int z = call.getArgument(2);
                return x >= 0 && x < 16 && z >= 0 && z < 16 ? sample : null;
            });
            component.generateLayer(writer, 0, 0, context);
        }
    }

    private static IrisObjectPlacement placement() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>(TREE));
        return placement;
    }

    /** A two-block trunk under a 3 x 3 canopy. */
    private IrisObject tree() {
        IrisObject object = new IrisObject(3, 3, 3);
        object.setLoadKey(TREE);
        object.setUnsigned(1, 0, 1, stone);
        object.setUnsigned(1, 1, 1, stone);
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                object.setUnsigned(x, 2, z, stone);
            }
        }
        return object;
    }

    private static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.materialKey()).thenReturn(key);
        when(state.isSolid()).thenReturn(true);
        return state;
    }

    private static IrisBiomePaletteLayer layer(NativeBlockState block) {
        IrisBiomePaletteLayer layer = mock(IrisBiomePaletteLayer.class);
        CNG height = mock(CNG.class);
        when(layer.getZoom()).thenReturn(1D);
        when(layer.getMinHeight()).thenReturn(1);
        when(layer.getMaxHeight()).thenReturn(1);
        when(layer.getSlopeCondition()).thenReturn(new IrisSlopeClip());
        when(layer.getHeightGenerator(any(), any())).thenReturn(height);
        when(height.fit(anyInt(), anyInt(), anyDouble(), anyDouble())).thenReturn(1);
        when(layer.get(any(), anyInt(), anyDouble(), anyDouble(), anyDouble(), any(PaletteLayerRuntime.class))).thenReturn(block);
        when(layer.get(any(), anyDouble(), anyDouble(), anyDouble(), any())).thenReturn(block);
        return layer;
    }
}
