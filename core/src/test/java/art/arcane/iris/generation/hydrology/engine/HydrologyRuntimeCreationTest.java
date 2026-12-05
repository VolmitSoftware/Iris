package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureQuery;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.raster.ChannelFluids;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PreparedHydrologyCacheIdentity;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.LogLevel;
import art.arcane.iris.testsupport.FakeHydrology;
import art.arcane.iris.testsupport.HydrologyPlanning;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static art.arcane.iris.testsupport.TestEngineEnvironment.withLiveEnvironment;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class HydrologyRuntimeCreationTest extends HydrologyRuntimeSupport {
    @Test
    public void caveFluidPoliciesAreCheckedWhenTheEngineLoads() {
        IrisDimension dimension = new IrisDimension();
        IrisRegion region = new IrisRegion();
        IrisBiome plain = new IrisBiome();
        IrisBiome flooded = new IrisBiome().setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water"));
        IrisBiome magma = new IrisBiome().setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("magma"));

        assertFalse(HydrologyRuntimeFactory.requireCaveFluids(dimension, List.of(region), List.of(plain), settings()));
        assertTrue(HydrologyRuntimeFactory.requireCaveFluids(dimension, List.of(region), List.of(plain, flooded), settings()));
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> HydrologyRuntimeFactory.requireCaveFluids(dimension, List.of(region), List.of(plain, magma), settings()));
        assertTrue(failure.getMessage(), failure.getMessage().contains("'magma'"));

        region.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water"));
        assertTrue(HydrologyRuntimeFactory.requireCaveFluids(dimension, List.of(region), List.of(plain), settings()));
        region.setHydrologyPolicy(null);
        dimension.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water"));
        assertTrue(HydrologyRuntimeFactory.requireCaveFluids(dimension, List.of(region), List.of(plain), settings()));
        dimension.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("magma"));
        failure = assertThrows(IllegalArgumentException.class,
                () -> HydrologyRuntimeFactory.requireCaveFluids(dimension, List.of(region), List.of(plain), settings()));
        assertTrue(failure.getMessage(), failure.getMessage().contains("'magma'"));
    }

    @Test
    public void createStaysDisabledWithoutHydrology() throws Exception {
        Engine engine = withLiveEnvironment(mock(Engine.class));
        IrisComplex complex = mock(IrisComplex.class);
        IrisDimension dimension = new IrisDimension();
        when(engine.getDimension()).thenReturn(dimension);
        assertDisabled(HydrologyRuntime.create(engine, complex));
        dimension.setHydrology(new IrisHydrology().setEnabled(false));
        HydrologyRuntime disabled = HydrologyRuntime.create(engine, complex);
        disabled.persistUnder(new PreparedHydrologyCacheIdentity("pack"));
        disabled.openPlanStore();
        assertDisabled(disabled);
        verifyNoInteractions(complex);
        verify(engine, never()).getComplex();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void createChecksEveryPolicyFluidWhetherCavePoolsAreOnOrOff() throws Exception {
        IrisDimension dimension = new IrisDimension().setRegions(new KList<>("tropical"));
        dimension.setLoadKey("main");
        dimension.setHydrology(new IrisHydrology().setEnabled(true).setDensity(0D));
        IrisRegion tropical = new IrisRegion().setLandBiomes(new KList<>("volcanoes"));
        tropical.setLoadKey("tropical");
        IrisBiome volcanoes = new IrisBiome().setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("magma"));
        volcanoes.setLoadKey("volcanoes");
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regions = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regions);
        when(data.getBiomeLoader()).thenReturn(biomes);
        when(regions.load("tropical")).thenReturn(tropical);
        when(biomes.load("volcanoes")).thenReturn(volcanoes);
        Engine engine = withLiveEnvironment(mock(Engine.class));
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getData()).thenReturn(data);
        when(engine.getSeedManager()).thenReturn(new SeedManager(1337L));
        when(engine.getHeight()).thenReturn(384);
        IrisComplex complex = mock(IrisComplex.class);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> HydrologyRuntime.create(engine, complex));
        assertTrue(failure.getMessage(), failure.getMessage().contains("'magma'") && failure.getMessage().contains("volcanoes"));

        dimension.getHydrology().getUnderground().getCavePools().setEnabled(false);
        assertEquals("Unknown hydrology fluid profile 'magma' in biome 'volcanoes' hydrologyPolicy.fluid; fluids defines [water]",
                assertThrows(IllegalArgumentException.class, () -> HydrologyRuntime.create(engine, complex)).getMessage());

        volcanoes.setHydrologyPolicy(null);
        tropical.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("magma"));
        assertEquals("Unknown hydrology fluid profile 'magma' in region 'tropical' hydrologyPolicy.fluid; fluids defines [water]",
                assertThrows(IllegalArgumentException.class, () -> HydrologyRuntime.create(engine, complex)).getMessage());

        tropical.setHydrologyPolicy(null);
        dimension.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("magma"));
        assertEquals("Unknown hydrology fluid profile 'magma' in dimension 'main' hydrologyPolicy.fluid; fluids defines [water]",
                assertThrows(IllegalArgumentException.class, () -> HydrologyRuntime.create(engine, complex)).getMessage());

        dimension.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water"));
        assertDisabled(HydrologyRuntime.create(engine, complex));
    }

    @Test(timeout = 180_000L)
    public void policyFluidsReachSpringsWithCavePoolsOff() throws Exception {
        try (EngineFixture.Environment ignored = EngineFixture.environment();
             EngineFixture fixture = new EngineFixture(EngineFixture.pack(temporaryFolder.newFolder().toPath(), false))) {
            IrisHydrology config = new IrisHydrology().setEnabled(true).setPrefetchRings(0);
            config.getUnderground().getCavePools().setEnabled(false);
            config.getUnderground().getCaveSprings().setFluid("water");
            fixture.dimension.setHydrology(config);
            fixture.dimension.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water"));

            assertFalse(caveFluidPolicies(fixture));
            config.getUnderground().getCaveSprings().setEnabled(true);
            assertTrue(caveFluidPolicies(fixture));
        }
    }

    private static boolean caveFluidPolicies(EngineFixture fixture) {
        HydrologyRuntime runtime = HydrologyRuntime.create(fixture.engine, fixture.complex);
        try {
            return runtime.caveFluidPolicies();
        } finally {
            HydrologyPlanning.closeAndAwaitStopped(runtime);
        }
    }

    @Test
    public void zeroDensitySkipsRuntimePlanningAfterValidatingSettings() throws Exception {
        Engine engine = withLiveEnvironment(mock(Engine.class));
        IrisComplex complex = mock(IrisComplex.class);
        IrisDimension dimension = new IrisDimension();
        dimension.setHydrology(new IrisHydrology().setEnabled(true).setDensity(0D));
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getSeedManager()).thenReturn(new SeedManager(1337L));
        when(engine.getHeight()).thenReturn(384);

        assertDisabled(HydrologyRuntime.create(engine, complex));
        verifyNoInteractions(complex);
        verify(engine, never()).getPlatformHooks();

        dimension.getHydrology().setDensity(-1D);
        assertThrows(IllegalArgumentException.class, () -> HydrologyRuntime.create(engine, complex));
    }

    @Test(timeout = 15_000L)
    public void nestedPreviewScopesStayNonblockingAndRestoreDemandSampling() throws Exception {
        try (FakeHydrology water = new FakeHydrology(() -> false, (x, z) -> 60, 40, 63)) {
            HydrologyRuntime runtime = spy(water.runtime);
            water.hold();
            try (HydrologyRuntime.PreviewScope outer = runtime.preview()) {
                assertTrue(runtime.raster(0, 0).provisional());
                try (HydrologyRuntime.PreviewScope inner = runtime.preview()) {
                    assertTrue(runtime.raster(1, 0).provisional());
                }
                assertTrue(runtime.raster(0, 1).provisional());
            }
            water.release();
            clearInvocations(runtime);

            assertFalse(runtime.raster(400, 400).provisional());
            verify(runtime, never()).rasterPreview(anyInt(), anyInt());
        }
    }

    @Test(timeout = 300_000L)
    public void createSavesPlansUnderTheWorldFolder() throws Exception {
        Path worldFolder = temporaryFolder.newFolder("world").toPath();
        Path root = worldFolder.resolve("iris").resolve("hydrology").resolve("main");
        Path older = Files.createDirectories(root.resolve("older"));
        Path oldest = Files.createDirectories(root.resolve("oldest"));
        Files.writeString(older.resolve("w-0-0.bin.gz"), "stale");
        Files.writeString(oldest.resolve("w-0-0.bin.gz"), "stale");
        Files.setLastModifiedTime(older, FileTime.fromMillis(2_000_000L));
        Files.setLastModifiedTime(oldest, FileTime.fromMillis(1_000_000L));
        try (EngineFixture.Environment ignored = EngineFixture.environment();
             EngineFixture fixture = new EngineFixture(EngineFixture.pack(temporaryFolder.newFolder().toPath(), false))) {
            IrisHydrology config = new IrisHydrology().setEnabled(true).setPrefetchRings(0);
            fixture.dimension.setHydrology(config);
            Engine engine = engine(fixture, worldFolder);
            long fingerprint = HydrologySettings.compile(config, new SeedManager(EngineFixture.SEED).getBodies(),
                    fixture.dimension.getFluidHeight(), 0, EngineFixture.HEIGHT).fingerprint();
            PreparedHydrologyCacheIdentity identity = new PreparedHydrologyCacheIdentity("pack");
            String scope = identity.planScope(new SeedManager(EngineFixture.SEED).getBodies(), fingerprint);
            HydrologyRuntime runtime = HydrologyRuntime.create(engine, fixture.complex);
            try {
                assertTrue(runtime.enabled());
                assertFalse(Files.exists(root.resolve(scope)));
                runtime.persistUnder(identity);
                runtime.openPlanStore();
                assertTrue(Files.isDirectory(root.resolve(scope)));
                ChunkWaterRaster raster = runtime.raster(40, -12);
                assertFalse(raster.provisional());
                assertSame(raster, runtime.rasterSnapshot(40, -12));
            } finally {
                HydrologyPlanning.closeAndAwaitStopped(runtime);
            }
            assertTrue(planFiles(root.resolve(scope), "w-") >= 9);
            assertTrue(planFiles(root.resolve(scope), "r-") >= 4);
            assertTrue(Files.exists(older.resolve("w-0-0.bin.gz")));
            assertFalse(Files.exists(oldest));
        }
    }

    @Test(timeout = 180_000L)
    public void createKeepsPlansInMemoryAndWarnsWhenTheWorldCannotStoreThem() throws Exception {
        try (EngineFixture.Environment environment = EngineFixture.environment();
             EngineFixture fixture = new EngineFixture(EngineFixture.pack(temporaryFolder.newFolder().toPath(), false))) {
            fixture.dimension.setHydrology(new IrisHydrology().setEnabled(true));
            HydrologyRuntime runtime = HydrologyRuntime.create(fixture.engine, fixture.complex);
            try {
                assertTrue(runtime.enabled());
                runtime.persistUnder(new PreparedHydrologyCacheIdentity("pack"));
                runtime.openPlanStore();
                verify(environment.platform).log(eq(LogLevel.WARN),
                        argThat((String message) -> message.contains("fixture-world") && message.contains("stay in memory")));
            } finally {
                HydrologyPlanning.closeAndAwaitStopped(runtime);
            }
        }
        FakePlanners planners = new FakePlanners(settings(1, true));
        assertEquals(70, runtime(planners, () -> false).raster(0, 0).waterHead(8, 8));
    }

    @Test(timeout = 300_000L)
    public void createKeepsPlansInMemoryAndReportsWhenThePlanDirectoryCannotBeOpened() throws Exception {
        Path worldFolder = temporaryFolder.newFolder("blocked-world").toPath();
        Files.writeString(worldFolder.resolve("iris"), "not a directory");
        try (EngineFixture.Environment environment = EngineFixture.environment();
             EngineFixture fixture = new EngineFixture(EngineFixture.pack(temporaryFolder.newFolder().toPath(), false))) {
            fixture.dimension.setHydrology(new IrisHydrology().setEnabled(true).setPrefetchRings(0));
            HydrologyRuntime runtime = HydrologyRuntime.create(engine(fixture, worldFolder), fixture.complex);
            try {
                runtime.persistUnder(new PreparedHydrologyCacheIdentity("pack"));
                runtime.openPlanStore();
                verify(environment.platform).reportError(
                        argThat((String message) -> message.contains("hydrology-world") && message.contains("cannot be saved")),
                        any(UncheckedIOException.class));
                assertFalse(runtime.raster(40, -12).provisional());
            } finally {
                HydrologyPlanning.closeAndAwaitStopped(runtime);
            }
            assertTrue(Files.isRegularFile(worldFolder.resolve("iris")));
        }
    }

    @Test
    public void closingTheRuntimeStopsItsTerrainSampling() {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyPlanCache cache = new HydrologyPlanCache(planners.settings, planners::region, planners::window, pool(planners, 1), () -> false);
        AtomicBoolean samplingStopped = new AtomicBoolean();
        HydrologyRuntime runtime = new HydrologyRuntime(planners.settings, cache, planners::natural, ChannelFluids.TIER, () -> false,
                planners.ticker::get, new HydrologyRuntime.EngineWiring(HydrologyBinding.UNBOUND, () -> samplingStopped.set(true),
                identity -> null, false));

        runtime.close();

        assertTrue(samplingStopped.get());
    }

    private static Engine engine(EngineFixture fixture, Path worldFolder) {
        Engine engine = withLiveEnvironment(mock(Engine.class, withSettings().stubOnly()));
        IrisWorld world = IrisWorld.builder().name("hydrology-world").worldFolder(worldFolder.toFile()).minHeight(-64).maxHeight(320).build();
        when(engine.getDimension()).thenReturn(fixture.dimension);
        when(engine.getSeedManager()).thenReturn(new SeedManager(EngineFixture.SEED));
        when(engine.getHeight()).thenReturn(EngineFixture.HEIGHT);
        when(engine.getPlatformHooks()).thenReturn(fixture.hooks);
        when(engine.getWorld()).thenReturn(world);
        return engine;
    }

    private static long planFiles(Path directory, String prefix) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().startsWith(prefix)).count();
        }
    }

    private static void assertDisabled(HydrologyRuntime runtime) throws TimeoutException {
        assertFalse(runtime.enabled());
        assertEquals(Optional.of("hydrology is off"), runtime.unavailable(HydrologyFeatureType.RIVER));
        assertEquals(0L, runtime.previewRevision());
        assertSame(ChunkWaterRaster.EMPTY, runtime.raster(0, 0));
        assertSame(ChunkWaterRaster.EMPTY, runtime.rasterSnapshot(0, 0));
        assertSame(ChunkWaterRaster.EMPTY, runtime.rasterAt(0, 0));
        assertEquals(Optional.empty(), runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 64, ANY, RUNNING));
        assertTrue(runtime.prepareWindowsAround(0, 0, 0, 0, 1).isDone());
        try (HydrologyPregeneration pregeneration = runtime.openPregeneration()) {
            pregeneration.prepare(List.of(new long[]{0L, 0L}));
        }
        assertSame(ChunkWaterRaster.EMPTY, runtime.rasterPreview(0, 0));
        assertEquals(HydrologyPlanPreview.EMPTY, runtime.planPreview(0, 0, 511, 511));
        runtime.close();
        assertEquals(0L, runtime.previewRevision());
    }
}
