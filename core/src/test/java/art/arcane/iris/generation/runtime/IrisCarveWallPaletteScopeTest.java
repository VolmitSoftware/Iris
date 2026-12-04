package art.arcane.iris.generation.runtime;

import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.stage.IrisCarveModifier;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.PaletteLayerRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

@RunWith(Parameterized.class)
public class IrisCarveWallPaletteScopeTest {
    @Parameters(name = "{0}")
    public static Collection<Object[]> scopes() {
        return List.of(
                new Object[]{Mode.NATURAL},
                new Object[]{Mode.CONTENT},
                new Object[]{Mode.DETACHED},
                new Object[]{Mode.ASSEMBLY}
        );
    }

    private final Mode mode;

    public IrisCarveWallPaletteScopeTest(Mode mode) {
        this.mode = mode;
    }

    @Test
    public void wallsUseTheDataOfTheirGenerationScope() throws Exception {
        verifyWalls(mode);
    }

    private static void verifyWalls(Mode mode) throws Exception {
        NativeBlockState air = block("minecraft:cave_air", false);
        NativeBlockState stone = block("minecraft:stone", true);
        NativeBlockState wall = block("minecraft:calcite", true);
        try (MockedStatic<BlockStates> blocks = mockStatic(BlockStates.class)) {
            blocks.when(() -> BlockStates.getState(anyString())).thenReturn(air);
            blocks.when(() -> BlockStates.isSolid(any())).thenAnswer(call ->
                    call.<NativeBlockState>getArgument(0).isSolid());
            Fixture fixture = new Fixture(air, wall);
            GenerationRuntime selected = mode == Mode.DETACHED ? fixture.detached : fixture.active;
            IrisData expectedData = mode == Mode.ASSEMBLY ? fixture.assemblyData : selected.data();
            IrisComplex expectedComplex = mode == Mode.ASSEMBLY ? fixture.assemblyComplex : selected.complex();
            fixture.expectedData = expectedData;
            doReturn(expectedComplex).when(fixture.context).getComplex();
            doReturn(mode == Mode.NATURAL).when(fixture.context).isNaturalTerrain();
            Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 64, 16);
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 64; y++) {
                    for (int z = 0; z < 16; z++) {
                        output.setRaw(x, y, z, stone);
                    }
                }
            }
            try (IrisEngine.GenerationRuntimeScope generation = fixture.engine.openGenerationRuntimeScope(
                    new IrisEngine.GenerationRuntimeBinding(fixture.engine, selected));
                 IrisContext.Scope context = IrisContext.open(fixture.engine, 71L, fixture.context)) {
                if (mode == Mode.ASSEMBLY) {
                    fixture.engine.threadState.setAssembly(fixture.assembly);
                }
                try {
                    assertSame(expectedData, fixture.engine.getData());
                    assertEquals(mode == Mode.NATURAL, expectedComplex.isNaturalTerrainContext());
                    fixture.modifier.onModify(-2, 3, output, false, fixture.context);
                    assertSame(expectedData, fixture.engine.getData());
                    assertEquals(12, fixture.paletteCalls.get());
                    for (int x = 0; x < 16; x++) {
                        for (int y = 0; y < 64; y++) {
                            for (int z = 0; z < 16; z++) {
                                NativeBlockState expected = stone;
                                for (int coordinate : new int[]{4, 8, 12}) {
                                    if (y == 10 && x == coordinate && z == coordinate) {
                                        expected = air;
                                    } else if (y == 10 && Math.abs(x - coordinate) + Math.abs(z - coordinate) == 1) {
                                        expected = wall;
                                    }
                                }
                                assertSame(expected, output.getRaw(x, y, z));
                            }
                        }
                    }
                    verify(fixture.chunk).release();
                    assertEquals(1, fixture.dataLookups.get());
                } finally {
                    fixture.engine.threadState.setAssembly(null);
                }
            }
            assertSame(fixture.active.data(), fixture.engine.getData());
        }
    }

    private static NativeBlockState block(String key, boolean solid) {
        NativeBlockState block = mock(NativeBlockState.class);
        doReturn(key).when(block).key();
        doReturn(solid).when(block).isSolid();
        return block;
    }

    private static void field(Object owner, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static GenerationRuntime runtime(IrisData data, IrisComplex complex, EngineMantle mantle) {
        GenerationRuntime runtime = mock(GenerationRuntime.class);
        doReturn(data).when(runtime).data();
        doReturn(complex).when(runtime).complex();
        doReturn(mantle).when(runtime).mantle();
        doReturn(mock(IrisDimension.class)).when(runtime).dimension();
        return runtime;
    }

    enum Mode {
        NATURAL,
        CONTENT,
        DETACHED,
        ASSEMBLY
    }

    private static final class Fixture {
        private final IrisEngine engine = mock(IrisEngine.class, CALLS_REAL_METHODS);
        private final IrisCarveModifier modifier = mock(IrisCarveModifier.class, CALLS_REAL_METHODS);
        private final ChunkContext context = mock(ChunkContext.class);
        private final MantleChunk<Matter> chunk;
        private final GenerationRuntime active;
        private final GenerationRuntime detached;
        private final IrisData assemblyData = MockPackData.create();
        private final IrisComplex assemblyComplex = mock(IrisComplex.class);
        private final EngineRuntimeBuilder.RuntimeAssembly assembly;
        private final AtomicInteger dataLookups = new AtomicInteger();
        private final AtomicInteger paletteCalls = new AtomicInteger();
        private IrisData expectedData;

        @SuppressWarnings("unchecked")
        private Fixture(NativeBlockState air, NativeBlockState wall) throws Exception {
            Mantle<Matter> mantle = mock(Mantle.class);
            doReturn(new KMap<>()).when(mantle).getLoadedRegions();
            chunk = mock(MantleChunk.class);
            EngineMantle engineMantle = mock(EngineMantle.class);
            doReturn(mantle).when(engineMantle).getMantle();
            doReturn(chunk).when(mantle).useChunk(-2, 3);
            IrisMatterSupport.ensureRegistered();
            Matter section = new IrisMatter(16, 16, 16);
            for (int coordinate : new int[]{4, 8, 12}) {
                section.slice(MatterCavern.class).set(coordinate, 10, coordinate, new MatterCavern(true, "", (byte) 0));
            }
            doReturn(1).when(chunk).sectionCount();
            doReturn(true).when(chunk).exists(0);
            doReturn(section).when(chunk).get(0);
            active = runtime(MockPackData.create(), mock(IrisComplex.class), engineMantle);
            detached = runtime(MockPackData.create(), mock(IrisComplex.class), engineMantle);
            EngineLifecycle lifecycle = new EngineLifecycle(mock(GenerationSessionManager.class),
                    mock(EngineBackgroundTasks.class), new EngineRuntimeRegistry(null));
            field(engine, IrisEngine.class, "lifecycle", lifecycle);
            EngineThreadState threadState = new EngineThreadState();
            field(engine, IrisEngine.class, "threadState", threadState);
            GenerationHistoryAttachment generationHistory = new GenerationHistoryAttachment();
            field(engine, IrisEngine.class, "generationHistory", generationHistory);
            EngineRuntimeRegistry runtimes = new EngineRuntimeRegistry(null);
            runtimes.addDetached(detached);
            EngineRuntime published = mock(EngineRuntime.class);
            doReturn(active).when(published).generation();
            runtimes.replaceActive(published);
            field(engine, IrisEngine.class, "runtimes", runtimes);
            EngineRuntimeView runtimeView = new EngineRuntimeView(threadState, runtimes);
            field(engine, IrisEngine.class, "runtimeView", runtimeView);
            field(engine, IrisEngine.class, "subterrain", new EngineSubterrain(runtimeView, generationHistory));
            field(engine, IrisEngine.class, "runtimeSelection", new GenerationRuntimeSelection(lifecycle, runtimes,
                    threadState, new RuntimeBindings(engine), new EngineNativeStructures(false), null));
            doReturn(IrisWorld.builder().minHeight(-64).maxHeight(0).build()).when(engine).getWorld();
            doReturn(64).when(engine).getHeight();
            doReturn(mock(EnginePlatformHooks.class)).when(engine).getPlatformHooks();
            doReturn(mock(EngineMetrics.class, RETURNS_DEEP_STUBS)).when(engine).getMetrics();
            doReturn(48).when(context).getRoundedHeight(anyInt(), anyInt());
            doReturn(ChunkWaterRaster.EMPTY).when(context).waterRaster();
            IrisComplex activeComplex = active.complex();
            IrisComplex detachedComplex = detached.complex();
            doCallRealMethod().when(activeComplex).isNaturalTerrainContext();
            doCallRealMethod().when(detachedComplex).isNaturalTerrainContext();
            doCallRealMethod().when(assemblyComplex).isNaturalTerrainContext();
            EngineTarget assemblyTarget = mock(EngineTarget.class);
            doReturn(engine.getWorld()).when(assemblyTarget).getWorld();
            doReturn(assemblyData).when(assemblyTarget).getData();
            doReturn(mock(IrisDimension.class)).when(assemblyTarget).getDimension();
            assembly = new EngineRuntimeBuilder.RuntimeAssembly(engine, 19, assemblyTarget);
            assembly.complex = assemblyComplex;
            assembly.mantle = engineMantle;
            IrisBiome biome = mock(IrisBiome.class);
            IrisBiomePaletteLayer palette = mock(IrisBiomePaletteLayer.class);
            doReturn(palette).when(biome).getWall();
            doAnswer(call -> {
                assertSame(expectedData, call.<PaletteLayerRuntime>getArgument(5).packRuntime().data());
                paletteCalls.incrementAndGet();
                return wall;
            }).when(palette).get(any(RNG.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), any(PaletteLayerRuntime.class));
            for (IrisComplex complex : new IrisComplex[]{activeComplex, detachedComplex, assemblyComplex}) {
                doReturn(ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> null)))
                        .when(complex).getTrueBiomeStream();
                doReturn(ProceduralStream.of((x, z) -> scopedBiome(biome), Interpolated.of(value -> 0D, value -> null)))
                        .when(complex).getCaveBiomeStream();
                doReturn(ProceduralStream.of((x, z) -> 48D, Interpolated.DOUBLE))
                        .when(complex).getHeightStream();
            }
            doAnswer(call -> scopedBiome(biome)).when(engine).getCaveBiome(anyInt(), anyInt(), anyInt(), any(IrisDimensionCarvingResolver.State.class));
            doReturn(engine).when(modifier).getEngine();
            doAnswer(call -> {
                dataLookups.incrementAndGet();
                return call.callRealMethod();
            }).when(modifier).getData();
            field(modifier, IrisCarveModifier.class, "rng", new RNG(319L));
            field(modifier, IrisCarveModifier.class, "AIR", air);
            field(modifier, IrisCarveModifier.class, "LAVA", air);
        }

        private IrisBiome scopedBiome(IrisBiome biome) {
            try (IrisEngine.GenerationRuntimeScope ignored = engine.openGenerationRuntimeScope(
                    new IrisEngine.GenerationRuntimeBinding(engine, active))) {
                assertSame(engine.threadState.assembly() == null ? active.data() : assemblyData, engine.getData());
            }
            return biome;
        }

    }
}
