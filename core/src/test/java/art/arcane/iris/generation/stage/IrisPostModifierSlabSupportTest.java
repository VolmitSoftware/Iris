package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.ChunkedDataCache;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.GroundFinish;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class IrisPostModifierSlabSupportTest {
    private static final int SURFACE = 12;
    private static final int PLANE_WIDTH = 5;
    private static final NativeBlockState AIR = state("minecraft:air", false, true, false);
    private static final NativeBlockState WATER = state("minecraft:water", false, false, true);
    private static final NativeBlockState STONE = state("minecraft:stone", true, false, false);
    private static final NativeBlockState SLAB = state("minecraft:cobblestone_slab", true, false, false);

    @Test
    public void supportedStepReceivesSmoothingBlock() throws ReflectiveOperationException {
        assertSame(SLAB, smoothedBlock(STONE));
    }

    @Test
    public void carvedAwaySurfaceDoesNotReceiveFloatingSmoothingBlock() throws ReflectiveOperationException {
        assertSame(AIR, smoothedBlock(AIR));
    }

    @Test
    public void fluidSurfaceDoesNotSupportSmoothingBlock() throws ReflectiveOperationException {
        assertSame(AIR, smoothedBlock(WATER));
    }

    /** A path a structure laid over a step of the land keeps clear of the biome's smoothing. */
    @Test
    public void groundAStructureShapedIsLeftAlone() {
        MantleChunks chunks = new MantleChunks(256);
        shapeColumns(chunks);
        assertOnlyNaturalColumnsAreSmoothed(chunks, () -> {
        });
    }

    /** The first chunk of a town is smoothed before the town is written. */
    @Test
    public void groundShapedAfterTheSmoothingLooksTheSame() {
        MantleChunks chunks = new MantleChunks(256);
        assertOnlyNaturalColumnsAreSmoothed(chunks, () -> shapeColumns(chunks));
    }

    @Test
    public void whatWasBuiltOnASmoothedColumnSinceStays() {
        MantleChunks chunks = new MantleChunks(256);
        Hunk<NativeBlockState> output = steppedLand(16);
        IrisPostModifier modifier = modifier(chunks);
        ChunkContext context = context();
        modifier.onModify(0, 0, output, false, context);
        shapeColumns(chunks);
        output.set(7, SURFACE + 1, 5, WATER);

        modifier.leaveShapedGround(0, 0, output, context);

        assertSame(WATER, output.get(7, SURFACE + 1, 5));
        assertSame(AIR, output.get(7, SURFACE + 1, 6));
    }

    private static void assertOnlyNaturalColumnsAreSmoothed(MantleChunks chunks, Runnable content) {
        Hunk<NativeBlockState> output = steppedLand(16);
        IrisPostModifier modifier = modifier(chunks);
        ChunkContext context = context();

        modifier.onModify(0, 0, output, false, context);
        content.run();
        modifier.leaveShapedGround(0, 0, output, context);

        assertSame(SLAB, output.get(7, SURFACE + 1, 4));
        assertSame(AIR, output.get(7, SURFACE + 1, 5));
        assertSame(AIR, output.get(7, SURFACE + 1, 6));
        assertSame(SLAB, output.get(7, SURFACE + 1, 7));
    }

    private static void shapeColumns(MantleChunks chunks) {
        chunks.set(7, SURFACE, 5, GroundFinish.class, GroundFinish.BARE);
        chunks.set(7, SURFACE, 6, GroundFinish.class, GroundFinish.PLANTED);
    }

    /** Level ground up to x 7, and one block higher from there on. */
    private static Hunk<NativeBlockState> steppedLand(int size) {
        Hunk<NativeBlockState> output = Hunk.newHunk(size, 24, size);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                for (int y = 0; y < output.getHeight(); y++) {
                    output.set(x, y, z, y <= SURFACE + (x > 7 ? 1 : 0) ? STONE : AIR);
                }
            }
        }
        return output;
    }

    private static IrisPostModifier modifier(MantleChunks chunks) {
        IrisDimension dimension = mock(IrisDimension.class);
        doReturn(true).when(dimension).isPostProcessingSlabs();
        ProceduralStream<Double> zero = mock(ProceduralStream.class);
        doReturn(0D).when(zero).get(anyDouble(), anyDouble());
        ProceduralStream<WaterRole> dry = mock(ProceduralStream.class);
        doReturn(WaterRole.NONE).when(dry).get(anyDouble(), anyDouble());
        IrisComplex complex = mock(IrisComplex.class);
        doReturn(zero).when(complex).getWaterHeadStream();
        doReturn(zero).when(complex).getSlopeStream();
        doReturn(dry).when(complex).getWaterRoleStream();
        EngineMantle mantle = mock(EngineMantle.class);
        doReturn(chunks.mantle()).when(mantle).getMantle();
        doAnswer(call -> SURFACE + (call.<Integer>getArgument(0) > 7 ? 1 : 0)).when(mantle).trueHeight(anyInt(), anyInt());
        Engine engine = mock(Engine.class);
        doReturn(complex).when(engine).getComplex();
        doReturn(dimension).when(engine).getDimension();
        doReturn(mantle).when(engine).getMantle();
        doReturn(new EngineMetrics(4)).when(engine).getMetrics();
        doReturn(mock(SeedManager.class)).when(engine).getSeedManager();
        return new IrisPostModifier(engine);
    }

    private static ChunkContext context() {
        IrisBiomePaletteLayer slabLayer = mock(IrisBiomePaletteLayer.class);
        doReturn(new IrisSlopeClip()).when(slabLayer).getSlopeCondition();
        doReturn(SLAB).when(slabLayer).get(any(RNG.class), anyDouble(), anyDouble(), anyDouble(), any());
        IrisBiome biome = mock(IrisBiome.class);
        doReturn(slabLayer).when(biome).getSlab();
        ChunkedDataCache<IrisBiome> biomes = mock(ChunkedDataCache.class);
        doReturn(biome).when(biomes).get(anyInt(), anyInt());
        ChunkContext context = mock(ChunkContext.class);
        doReturn(biomes).when(context).getBiome();
        AtomicReference<PostChanges> changes = new AtomicReference<>();
        doAnswer(call -> {
            changes.set(call.getArgument(0));
            return null;
        }).when(context).setPostChanges(any());
        doAnswer(call -> changes.get()).when(context).getPostChanges();
        return context;
    }

    @SuppressWarnings("unchecked")
    private NativeBlockState smoothedBlock(NativeBlockState support) throws ReflectiveOperationException {
        Hunk<NativeBlockState> output = Hunk.newHunk(3, 24, 3);
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                for (int y = 0; y < output.getHeight(); y++) {
                    output.set(x, y, z, y <= SURFACE ? STONE : AIR);
                }
            }
        }
        output.set(1, SURFACE, 1, support);
        output.set(2, SURFACE + 1, 1, STONE);

        IrisBiomePaletteLayer slabLayer = mock(IrisBiomePaletteLayer.class);
        doReturn(new IrisSlopeClip()).when(slabLayer).getSlopeCondition();
        doReturn(SLAB).when(slabLayer).get(any(RNG.class), anyDouble(), anyDouble(), anyDouble(), any());
        IrisBiome biome = mock(IrisBiome.class);
        doReturn(slabLayer).when(biome).getSlab();
        ChunkedDataCache<IrisBiome> biomes = mock(ChunkedDataCache.class);
        doReturn(biome).when(biomes).get(1, 1);
        ChunkContext context = mock(ChunkContext.class);
        doReturn(biomes).when(context).getBiome();

        ProceduralStream<Double> zeroStream = mock(ProceduralStream.class);
        doReturn(0D).when(zeroStream).get(anyDouble(), anyDouble());
        IrisComplex complex = mock(IrisComplex.class);
        doReturn(zeroStream).when(complex).getWaterHeadStream();
        doReturn(zeroStream).when(complex).getSlopeStream();
        Engine engine = mock(Engine.class);
        doReturn(complex).when(engine).getComplex();
        doReturn(mock(IrisData.class)).when(engine).getData();

        IrisPostModifier modifier = mock(IrisPostModifier.class, CALLS_REAL_METHODS);
        doReturn(engine).when(modifier).getEngine();
        Field rng = IrisPostModifier.class.getDeclaredField("rng");
        rng.setAccessible(true);
        rng.set(modifier, new RNG(88L));
        int[] heights = new int[PLANE_WIDTH * PLANE_WIDTH];
        Arrays.fill(heights, SURFACE);
        heights[2 * PLANE_WIDTH + 3] = SURFACE + 1;

        Method post = IrisPostModifier.class.getDeclaredMethod("post", int.class, int.class, Hunk.class,
                int.class, int.class, ChunkContext.class, int[].class, boolean[].class, int.class, boolean.class, boolean.class, PostChanges.class);
        post.setAccessible(true);
        post.invoke(modifier, 1, 1, output, 1, 1, context, heights, new boolean[heights.length], PLANE_WIDTH, false, true, new PostChanges());
        return output.get(1, SURFACE + 1, 1);
    }

    private static NativeBlockState state(String key, boolean solid, boolean air, boolean fluid) {
        NativeBlockState state = mock(NativeBlockState.class);
        doReturn(key).when(state).key();
        doReturn(key).when(state).materialKey();
        doReturn(solid).when(state).isSolid();
        doReturn(air).when(state).isAir();
        doReturn(fluid).when(state).isFluid();
        return state;
    }
}
