package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.ChunkedDataCache;
import art.arcane.iris.generation.decoration.DecorationColumn;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.decoration.IrisCeilingDecorator;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisShoreLineDecorator;
import art.arcane.iris.generation.decoration.IrisSurfaceDecorator;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineDecorator;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A decorant actuator over mocked decorators, actuating chunk 11,-4 with stone at y 60 in column 0,0. */
final class DecorantFixture {
    static final int CHUNK_X = 11;
    static final int CHUNK_Z = -4;
    static final int WORLD_HEIGHT = 96;
    static final int SURFACE_Y = 60;
    static final double DEFAULT_WATER_HEAD = 40D;

    final Engine engine = mock(Engine.class);
    final IrisComplex complex = mock(IrisComplex.class);
    final ChunkContext context = mock(ChunkContext.class);
    final IrisBiome biome = mock(IrisBiome.class);
    final IrisDimension dimension = new IrisDimension();
    final EngineMetrics metrics = new EngineMetrics(8);
    final IrisSurfaceDecorator surface = mock(IrisSurfaceDecorator.class);
    final IrisCeilingDecorator ceiling = mock(IrisCeilingDecorator.class);
    final HydrologyVegetation vegetation = mock(HydrologyVegetation.class);
    final IrisShoreLineDecorator shore = mock(IrisShoreLineDecorator.class);
    final EngineDecorator seaSurface = mock(EngineDecorator.class);
    final EngineDecorator seaFloor = mock(EngineDecorator.class);
    final IrisDecorantActuator actuator = mock(IrisDecorantActuator.class, CALLS_REAL_METHODS);
    final Hunk<NativeBlockState> output;

    DecorantFixture(WaterRole role) {
        this(role, 1, 1);
    }

    DecorantFixture(WaterRole role, int width, int depth) {
        output = Hunk.newArrayHunk(width, WORLD_HEIGHT, depth);
        output.set(0, SURFACE_Y, 0, stone());
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getHeight()).thenReturn(WORLD_HEIGHT);
        when(engine.getMetrics()).thenReturn(metrics);
        when(complex.allowsNewDiscreteContentAt(CHUNK_X, CHUNK_Z)).thenReturn(true);
        when(complex.getWaterRoleStream()).thenReturn(ProceduralStream.of((x, z) -> role, Interpolated.of(value -> 0D, value -> role)));
        waterHead(DEFAULT_WATER_HEAD);
        when(biome.getDecorators()).thenReturn(new KList<>(mock(IrisDecorator.class)));
        height(SURFACE_Y);
        when(context.getBiome()).thenReturn(new ChunkedDataCache<>(
                ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome)), CHUNK_X, CHUNK_Z, false));
        doReturn(engine).when(actuator).getEngine();
        doReturn(surface).when(actuator).getSurfaceDecorator();
        doReturn(ceiling).when(actuator).getCeilingDecorator();
        doReturn(vegetation).when(actuator).getHydrologyVegetation();
        doReturn(shore).when(actuator).getShoreLineDecorator();
        doReturn(seaSurface).when(actuator).getSeaSurfaceDecorator();
        doReturn(seaFloor).when(actuator).getSeaFloorDecorator();
    }

    DecorantFixture waterHead(double head) {
        when(complex.getWaterHeadStream()).thenReturn(ProceduralStream.ofDouble((x, z) -> head));
        return this;
    }

    DecorantFixture height(int height) {
        when(context.getRoundedHeight(0, 0)).thenReturn(height);
        return this;
    }

    void actuate() {
        actuator.onActuate(CHUNK_X, CHUNK_Z, output, false, context);
    }

    /**
     * Matches the decoration column at the given position. The actuator moves one column through the chunk, so this
     * reads its position when verified; the fixtures open a single column to decoration, which keeps that exact.
     */
    static DecorationColumn columnAt(Hunk<NativeBlockState> output, int localX, int localZ, int worldX, int worldZ) {
        return argThat(column -> column != null && column.output() == output
                && column.localX() == localX && column.localZ() == localZ
                && column.worldX() == worldX && column.worldZ() == worldZ);
    }

    static NativeBlockState stone() {
        NativeBlockState stone = state("minecraft:stone");
        when(stone.isSolid()).thenReturn(true);
        return stone;
    }

    static NativeBlockState water() {
        NativeBlockState water = state("minecraft:water");
        doReturn(true).when(water).isWater();
        return water;
    }

    static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        doReturn(key).when(state).key();
        return state;
    }
}
