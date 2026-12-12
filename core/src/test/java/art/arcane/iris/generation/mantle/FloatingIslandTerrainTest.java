package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingBottomPaletteMode;
import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.FloatingIslandSamples;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.biome.PaletteLayerRuntime;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.stage.FloatingIslandColumnPainter;
import art.arcane.iris.generation.stage.IrisFloatingChildBiomeModifier;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class FloatingIslandTerrainTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private static final int CHUNK = -16;
    private static final int HEIGHT = 64;

    private final NativeBlockState first = mock(NativeBlockState.class);
    private final NativeBlockState second = mock(NativeBlockState.class);
    private final NativeBlockState third = mock(NativeBlockState.class);

    @Test
    public void islandTerrainMatchesWhatTheModifierPaints() {
        IrisFloatingChildBiomes entry = new IrisFloatingChildBiomes().setBiome("");
        IrisBiome locked = new IrisBiome().setLockLayers(true).setLockLayersMax(16)
                .setLayers(new KList<>(layer(first), layer(second), layer(third)))
                .setFloatingChildBiomes(new KList<>(entry));
        IrisFloatingChildBiomes ordinaryEntry = new IrisFloatingChildBiomes().setBiome("");
        IrisBiome ordinary = new IrisBiome().setLayers(new KList<>(layer(first), layer(second), layer(third)))
                .setFloatingChildBiomes(new KList<>(ordinaryEntry));
        IrisFloatingChildBiomes mirrored = new IrisFloatingChildBiomes().setBiome("")
                .setBottomPaletteMode(FloatingBottomPaletteMode.MIRROR_TOP);
        IrisFloatingChildBiomes custom = new IrisFloatingChildBiomes().setBiome("")
                .setBottomPaletteMode(FloatingBottomPaletteMode.CUSTOM)
                .setBottomPalette(new KList<>(layer(mock(NativeBlockState.class))));
        IrisFloatingChildBiomes pond = new IrisFloatingChildBiomes().setBiome("").setLocalFluidHeight(6);
        boolean[] gaps = {true, false, false, false, false, false, false, false, true, false, true};

        Map<Integer, FloatingIslandSample> samples = new HashMap<>();
        Map<Integer, IrisBiome> parents = new HashMap<>();
        column(samples, parents, 0, locked, FloatingIslandSamples.of(entry, 18, solid(3)));
        column(samples, parents, 1, locked, FloatingIslandSamples.of(entry, 17, solid(4)));
        column(samples, parents, 2, locked, FloatingIslandSamples.of(entry, 19, solid(3)));
        column(samples, parents, 3, locked, FloatingIslandSamples.of(entry, 10, gaps));
        column(samples, parents, 4, locked, FloatingIslandSamples.of(mirrored, 10, gaps));
        column(samples, parents, 5, locked, FloatingIslandSamples.of(custom, 10, gaps));
        column(samples, parents, 6, ordinary, FloatingIslandSamples.of(ordinaryEntry, 10, gaps));
        column(samples, parents, 7, ordinary, FloatingIslandSamples.of(pond, 10, gaps));

        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        PackRuntime runtime = PackRuntime.forEngine(engine, engine.getData());
        when(engine.getPackRuntime()).thenReturn(runtime);
        when(engine.getSubterrainCell(anyInt(), anyInt(), anyInt())).thenReturn(null);
        when(engine.getComplex().allowsNewDiscreteContentAt(anyInt(), anyInt())).thenReturn(false);
        when(engine.getComplex().getWaterRoleStream()).thenReturn(ProceduralStream.of((x, z) -> WaterRole.NONE,
                Interpolated.of(value -> 0D, value -> WaterRole.NONE)));
        FloatingIslandBoundarySampler boundary = mock(FloatingIslandBoundarySampler.class);
        when(boundary.parent(anyInt(), anyInt())).thenAnswer(call -> parents.get(columnIndex(call.getArgument(0), call.getArgument(1))));
        ChunkContext context = mock(ChunkContext.class);
        when(context.getFloatingIslandBoundarySampler()).thenReturn(boundary);

        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, HEIGHT, 16);
        IslandObjectPlacer placer = IslandObjectPlacer.top(mock(MantleWriter.class),
                (x, z) -> samples.get(columnIndex(x, z)),
                new FloatingIslandTerrain(new FloatingIslandColumnPainter(engine), boundary, PackRuntime.of(engine, engine.getData()), HEIGHT),
                entry, 20);
        try (MockedStatic<FloatingIslandSample> sampling = mockStatic(FloatingIslandSample.class);
             MockedStatic<B> blocks = mockStatic(B.class, CALLS_REAL_METHODS)) {
            blocks.when(() -> B.getState("minecraft:stone")).thenReturn(first);
            for (Map.Entry<Integer, FloatingIslandSample> column : samples.entrySet()) {
                int x = CHUNK + column.getKey();
                sampling.when(() -> FloatingIslandSample.sampleMemoized(eq(parents.get(column.getKey())), eq(x), eq(CHUNK),
                        anyInt(), anyLong(), any(PackRuntime.class), eq(boundary))).thenReturn(column.getValue());
            }
            new IrisFloatingChildBiomeModifier(engine).onModify(CHUNK, CHUNK, output, false, context);

            assertSame(first, placer.getTerrain(CHUNK, 20, CHUNK));
            assertSame(third, placer.getTerrain(CHUNK + 3, 18, CHUNK));
            assertSame(second, placer.getTerrain(CHUNK + 3, 10, CHUNK));
            assertFalse(placer.getTerrain(CHUNK, 21, CHUNK).isSolid());
            for (int xf = 0; xf < 16; xf++) {
                for (int y = 0; y < HEIGHT; y++) {
                    NativeBlockState painted = output.get(xf, y, 0);
                    NativeBlockState terrain = placer.getTerrain(CHUNK + xf, y, CHUNK);
                    assertNotNull(terrain);
                    if (painted != null) {
                        assertSame("x=" + xf + " y=" + y, painted, terrain);
                    } else {
                        assertFalse("x=" + xf + " y=" + y, terrain.isSolid());
                    }
                }
            }
        }
    }

    private static void column(Map<Integer, FloatingIslandSample> samples, Map<Integer, IrisBiome> parents, int xf,
                               IrisBiome parent, FloatingIslandSample sample) {
        samples.put(xf, sample);
        parents.put(xf, parent);
    }

    private static Integer columnIndex(int x, int z) {
        return z == CHUNK && x >= CHUNK && x < CHUNK + 16 ? x - CHUNK : null;
    }

    private static boolean[] solid(int thickness) {
        boolean[] mask = new boolean[thickness];
        Arrays.fill(mask, true);
        return mask;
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
