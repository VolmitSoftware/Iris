package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisComplexSurfaceBiomeTest {
    private static final int INLAND_SEA_LEVEL = 85;

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private IrisSettings previousSettings;

    @Before
    public void prepareRuntime() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.platformName()).thenReturn("bukkit");
        IrisPlatforms.bind(platform);
    }

    @After
    public void releaseRuntime() {
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }

    @Test(timeout = 120_000L)
    public void shoreBandTakesTheInheritedPolicyShoreBiomeWithinItsWidth() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), "{\"shoreBiomes\":[\"sand\"]}", null);
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            int shore = 0;
            int inland = 0;
            for (int chunkX = 0; chunkX < 4; chunkX++) {
                for (int chunkZ = 0; chunkZ < 4; chunkZ++) {
                    ChunkWaterRaster raster = fixture.hydrology.runtime.raster(chunkX, chunkZ);
                    for (int index = 0; index < 256; index++) {
                        int localX = index & 15;
                        int localZ = index >> 4;
                        int distance = raster.shoreDistance(localX, localZ);
                        IrisBiome biome = fixture.complex.getTrueBiomeStream().get((chunkX << 4) + localX, (chunkZ << 4) + localZ);
                        if (!raster.empty() && distance >= 1 && distance <= 6) {
                            shore++;
                            assertEquals("sand", biome.getLoadKey());
                            assertEquals(InferredType.SHORE, biome.getInferredType());
                        } else {
                            inland++;
                            assertEquals("plain", biome.getLoadKey());
                        }
                    }
                }
            }
            assertTrue(shore > 0);
            assertTrue(inland > 0);
            assertEquals("plain", fixture.complex.getTrueBiomeStream().get(8, 8).getLoadKey());
            assertEquals(WaterRole.POND, fixture.hydrology.runtime.raster(0, 0).role(8, 8));
        }
    }

    @Test(timeout = 120_000L)
    public void biomePolicyOverridesTheShoreBiomesAndAnEmptyListClearsThem() throws Exception {
        Path cleared = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), "{\"shoreBiomes\":[\"sand\"]}",
                "{\"shoreBiomes\":[]}");
        try (HydrologyFixture fixture = new HydrologyFixture(cleared)) {
            int column = shoreColumn(fixture, 1);
            assertEquals("plain", fixture.complex.getTrueBiomeStream().get(column, 8).getLoadKey());
        }
        Path inherited = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), null, null);
        try (HydrologyFixture fixture = new HydrologyFixture(inherited)) {
            int column = shoreColumn(fixture, 1);
            assertEquals("dune", fixture.complex.getTrueBiomeStream().get(column, 8).getLoadKey());
        }
    }

    @Test(timeout = 120_000L)
    public void mainThreadProvisionalShoreAnswersNaturallyAndIsNeverCached() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), "{\"shoreBiomes\":[\"sand\"]}", null);
        int column;
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            column = shoreColumn(fixture, 1);
        }
        try (HydrologyFixture cold = new HydrologyFixture(pack)) {
            cold.hydrology.hold();
            cold.mainThread.set(true);
            assertThrows(ProvisionalSampling.Unmemoizable.class,
                    () -> ProvisionalSampling.memoizable(() -> cold.complex.getTrueBiomeStream().get(column, 8)));
            assertEquals("plain", cold.complex.getTrueBiomeStream().get(column, 8).getLoadKey());
            cold.hydrology.release();
            cold.hydrology.awaitSnapshot(column >> 4, 0);
            assertEquals("sand", cold.complex.getTrueBiomeStream().get(column, 8).getLoadKey());
            cold.mainThread.set(false);
            assertEquals("sand", cold.complex.getTrueBiomeStream().get(column, 8).getLoadKey());
        }
    }

    @Test
    public void shorePolicyInheritsBiomeThenParentsThenRegionThenDimension() {
        ShorePolicyPack pack = new ShorePolicyPack();
        assertEquals("dune", shoreSelect(pack, 1).getLoadKey());
        pack.region.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("sand")));
        assertEquals("sand", shoreSelect(pack, 4).getLoadKey());
        assertNull(shoreSelect(pack, 5));
        IrisBiome parent = pack.biome("highland");
        parent.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("gravel")).setShoreBiomeWidth(6));
        IrisBiome grandparent = pack.biome("upland");
        grandparent.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("dune")).setShoreBiomeWidth(8));
        List<IrisBiome> child = List.of(pack.inland, parent, grandparent);
        assertEquals("gravel", shoreSelect(pack, child, 6).getLoadKey());
        assertNull(shoreSelect(pack, child, 7));
        parent.getHydrologyPolicy().setShoreBiomeWidth(null);
        assertEquals("gravel", shoreSelect(pack, child, 8).getLoadKey());
        pack.inland.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("sand")).setShoreBiomeWidth(8));
        assertEquals("sand", shoreSelect(pack, 8).getLoadKey());
        assertEquals("sand", shoreSelect(pack, child, 8).getLoadKey());
        assertSame(InferredType.SHORE, shoreSelect(pack, 8).getInferredType());
    }

    @Test
    public void shorePolicyEmptyListOrZeroWidthPlacesNoShoreBiome() {
        ShorePolicyPack pack = new ShorePolicyPack();
        pack.region.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>()));
        assertNull(shoreSelect(pack, 1));
        pack.region.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomeWidth(0));
        assertNull(new HydrologyShoreBiomes(pack.dimension, pack.data, 7L).select(List.of(pack.inland), pack.region, 0, 0, 1));
        assertNull(new HydrologyShoreBiomes(new IrisDimension(), pack.data, 7L).select(List.of(pack.inland), new IrisRegion(), 0, 0, 1));
    }

    @Test
    public void severalShoreBiomesPickOnePerPatchDeterministically() {
        ShorePolicyPack pack = new ShorePolicyPack();
        pack.region.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("sand", "dune", "gravel")));
        HydrologyShoreBiomes shores = new HydrologyShoreBiomes(pack.dimension, pack.data, 7L);
        HydrologyShoreBiomes again = new HydrologyShoreBiomes(pack.dimension, pack.data, 7L);
        List<IrisBiome> inland = List.of(pack.inland);
        Set<String> picked = new HashSet<>();
        for (int patch = -8; patch < 8; patch++) {
            IrisBiome first = shores.select(inland, pack.region, patch * 64, 0, 2);
            assertEquals(first.getLoadKey(), shores.select(inland, pack.region, patch * 64 + 63, 63, 2).getLoadKey());
            assertEquals(first.getLoadKey(), again.select(inland, pack.region, patch * 64 + 17, 40, 1).getLoadKey());
            picked.add(first.getLoadKey());
        }
        assertTrue(picked.toString(), picked.size() > 1);
    }

    @Test
    public void missingShoreBiomeFailsNamingIt() {
        ShorePolicyPack pack = new ShorePolicyPack();
        pack.region.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("ghost")));
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> shoreSelect(pack, 1));
        assertTrue(failure.getMessage(), failure.getMessage().contains("'ghost' listed by region coast for biome plain in region coast"));
        IrisBiome parent = pack.biome("highland");
        parent.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("phantom")));
        failure = assertThrows(IllegalStateException.class, () -> shoreSelect(pack, List.of(pack.inland, parent), 1));
        assertTrue(failure.getMessage(), failure.getMessage().contains("'phantom' listed by biome highland for biome plain in region coast"));
        pack.region.setHydrologyPolicy(null);
        pack.dimension.getHydrologyPolicy().setShoreBiomes(new KList<>("wraith"));
        failure = assertThrows(IllegalStateException.class, () -> shoreSelect(pack, 1));
        assertTrue(failure.getMessage(), failure.getMessage().contains("'wraith' listed by dimension "));
    }

    @Test
    public void shoreBandsNeedAPositiveWidthAtSomeScope() {
        IrisDimension dimension = new IrisDimension().setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("dune")));
        IrisRegion region = new IrisRegion().setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomeWidth(0));
        IrisBiome biome = new IrisBiome();
        assertFalse(HydrologyShoreBiomes.banded(dimension, List.of(region), List.of(biome)));
        biome.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomeWidth(3));
        assertTrue(HydrologyShoreBiomes.banded(dimension, List.of(region), List.of(biome)));
        biome.setHydrologyPolicy(null);
        region.getHydrologyPolicy().setShoreBiomeWidth(2);
        assertTrue(HydrologyShoreBiomes.banded(dimension, List.of(region), List.of(biome)));
        region.setHydrologyPolicy(null);
        dimension.getHydrologyPolicy().setShoreBiomeWidth(1);
        assertTrue(HydrologyShoreBiomes.banded(dimension, List.of(region), List.of(biome)));
    }

    private static IrisBiome shoreSelect(ShorePolicyPack pack, int distance) {
        return shoreSelect(pack, List.of(pack.inland), distance);
    }

    private static IrisBiome shoreSelect(ShorePolicyPack pack, List<IrisBiome> lineage, int distance) {
        return new HydrologyShoreBiomes(pack.dimension, pack.data, 7L).select(lineage, pack.region, 10, 20, distance);
    }

    private static final class ShorePolicyPack {
        private final IrisData data = mock(IrisData.class);
        private final IrisDimension dimension = new IrisDimension().setHydrologyPolicy(new IrisHydrologyPolicy()
                .setShoreBiomes(new KList<>("dune")).setShoreBiomeWidth(4));
        private final IrisRegion region = new IrisRegion();
        private final IrisBiome inland;

        @SuppressWarnings("unchecked")
        private ShorePolicyPack() {
            ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class);
            when(data.getBiomeLoader()).thenReturn(biomes);
            inland = biome("plain");
            when(biomes.load("plain")).thenReturn(inland);
            when(biomes.load("sand")).thenReturn(biome("sand"));
            when(biomes.load("dune")).thenReturn(biome("dune"));
            when(biomes.load("gravel")).thenReturn(biome("gravel"));
            region.setLoadKey("coast");
        }

        private IrisBiome biome(String key) {
            IrisBiome biome = new IrisBiome();
            biome.setLoadKey(key);
            biome.setLoader(data);
            return biome;
        }
    }

    @Test(timeout = 120_000L)
    public void pondAboveSeaLevelKeepsTheLandBiomeOverAFloorBelowIt() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), null, null);
        Files.writeString(pack.resolve("dimensions/main.json"), """
                {"regions":["plain"],"landChance":1,"fluidHeight":%d,"carvingEnabled":false}
                """.formatted(INLAND_SEA_LEVEL));
        Files.writeString(pack.resolve("regions/plain.json"), "{\"landBiomes\":[\"plain\"],\"seaBiomes\":[\"ocean\"]}");
        Files.writeString(pack.resolve("biomes/ocean.json"), "{\"generators\":[{\"generator\":\"flat\",\"min\":10,\"max\":10}]}");
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            ChunkWaterRaster raster = fixture.hydrology.runtime.raster(0, 0);
            int sea = fixture.engine.getDimension().getFluidHeight();
            assertEquals(WaterRole.POND, raster.role(8, 8));
            assertTrue("the pond floor sits below sea level", raster.terrainHeight(8, 8) < sea);
            assertTrue("the pond surface sits above sea level", raster.waterHead(8, 8) > sea);
            assertTrue("the land around the pond sits above sea level", HydrologyFixture.NATURAL > sea);
            assertEquals("plain", fixture.complex.getTrueBiomeStream().get(8, 8).getLoadKey());
        }
    }

    @Test(timeout = 120_000L)
    public void theTrueBiomeIsOneOfThoseToldWithoutPlanningRivers() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), null, null);
        Files.writeString(pack.resolve("regions/plain.json"), """
                {"landBiomes":["plain"],"seaBiomes":["ocean"],"shoreBiomes":["beach"],"hydrologyPolicy":{"shoreBiomes":["sand"]}}
                """);
        for (String biome : List.of("ocean", "beach")) {
            Files.writeString(pack.resolve("biomes/" + biome + ".json"), "{\"generators\":[{\"generator\":\"flat\",\"min\":10,\"max\":10}]}");
        }
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            int sea = fixture.engine.getDimension().getFluidHeight();
            fixture.complex.setNaturalHeightStream(ProceduralStream.ofDouble((x, z) -> x < 64 ? HydrologyFixture.NATURAL : sea + x - 84D));
            KList<KList<IrisBiome>> possible = new KList<>();
            for (int x = 0; x < 128; x++) {
                possible.add(fixture.complex.possibleTrueBiomes(x, 8));
            }
            assertEquals(0, fixture.hydrology.windowCalls.get());

            Set<String> seen = new HashSet<>();
            for (int x = 0; x < 128; x++) {
                IrisBiome biome = fixture.complex.getTrueBiomeStream().get(x, 8);
                assertTrue(biome.getLoadKey() + " at " + x, possible.get(x).stream().anyMatch(told -> told == biome));
                seen.add(biome.getLoadKey());
            }
            assertEquals(Set.of("plain", "ocean", "beach", "sand"), seen);
        }
    }

    private static int shoreColumn(HydrologyFixture fixture, int distance) {
        for (int x = 0; x < 64; x++) {
            ChunkWaterRaster raster = fixture.hydrology.runtime.raster(x >> 4, 0);
            if (!raster.empty() && raster.shoreDistance(x & 15, 8) == distance) {
                return x;
            }
        }
        throw new AssertionError("No column at shore distance " + distance + " along z=8");
    }

    @Test
    public void naturalSlopeMatchesTheRangeThreeStreamFormula() {
        assertEquals(5D, IrisComplex.calculateNaturalSlope(10D, 13D, 14D), 0D);
    }

    @Test
    public void elevatedRiverBankUsesTheLocalWaterHead() {
        IrisBiome base = mock(IrisBiome.class);
        IrisBiome sea = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(false).when(base).isAquatic();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                68D,
                base,
                region,
                12D,
                18D,
                70D,
                constant(base),
                constant(sea),
                constant(base),
                constantSlope(0D)
        );

        assertSame(sea, resolved);
    }

    @Test
    public void shorelineHeightSelectsShoreBiome() {
        IrisBiome base = mock(IrisBiome.class);
        IrisBiome shore = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                63D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(base),
                constant(base),
                constant(shore),
                constantSlope(0D)
        );

        assertSame(shore, resolved);
    }

    @Test
    public void shorelineWithoutShoreBiomesKeepsTheBaseBiome() {
        IrisBiome base = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                63D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(base),
                constant(base),
                IrisComplex.NO_BIOMES,
                constantSlope(0D)
        );

        assertSame(base, resolved);
    }

    @Test
    public void belowFluidWithoutSeaBiomesKeepsTheBaseBiome() {
        IrisBiome base = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(true).when(base).isLand();
        doReturn(false).when(base).isAquatic();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                50D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(base),
                IrisComplex.NO_BIOMES,
                IrisComplex.NO_BIOMES,
                constantSlope(0D)
        );

        assertSame(base, resolved);
    }

    @Test
    public void continentSeaInARegionWithoutSeaBiomesPicksFromLand() {
        IrisRegion sealess = mock(IrisRegion.class);
        IrisRegion coastal = mock(IrisRegion.class);
        IrisBiome sea = mock(IrisBiome.class);
        java.util.Map<IrisRegion, java.util.Map<InferredType, ProceduralStream<IrisBiome>>> streams =
                IrisComplex.compileInferredBiomeStreams(List.of(sealess, coastal),
                        (IrisRegion region, InferredType type) -> region == sealess && type == InferredType.SEA
                                ? IrisComplex.NO_BIOMES : constant(sea));

        assertEquals(InferredType.LAND, IrisComplex.baseType(streams, sealess, InferredType.SEA));
        assertEquals(InferredType.LAND, IrisComplex.baseType(streams, sealess, InferredType.LAND));
        assertEquals(InferredType.SEA, IrisComplex.baseType(streams, coastal, InferredType.SEA));
        assertTrue(IrisComplex.lacks(streams, InferredType.SEA));
        assertFalse(IrisComplex.lacks(IrisComplex.compileInferredBiomeStreams(List.of(coastal),
                (IrisRegion region, InferredType type) -> constant(sea)), InferredType.SEA));
    }

    @Test
    public void regionWithoutUsableLandBiomesFailsNamingIt() {
        IrisRegion listed = new IrisRegion();
        listed.setLoadKey("void");
        listed.setLandBiomes(IrisBiomeEntry.plainList("gone"));
        IrisRegion unlisted = new IrisRegion();
        unlisted.setLoadKey("bare");

        IllegalStateException excluded = assertThrows(IllegalStateException.class,
                () -> IrisComplex.requireLandBiomes(listed, new KList<>()));
        IllegalStateException empty = assertThrows(IllegalStateException.class,
                () -> IrisComplex.requireLandBiomes(unlisted, new KList<>()));
        KList<IrisBiome> land = new KList<>(new IrisBiome());

        assertTrue(excluded.getMessage(), excluded.getMessage().contains("Region 'void'"));
        assertTrue(excluded.getMessage(), excluded.getMessage().contains("Minecraft version"));
        assertTrue(empty.getMessage(), empty.getMessage().contains("Region 'bare'"));
        assertSame(land, IrisComplex.requireLandBiomes(unlisted, land));
    }

    @Test
    public void raisedAquaticBiomeReturnsToLand() {
        IrisBiome aquatic = mock(IrisBiome.class);
        IrisBiome land = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(aquatic).isShore();
        doReturn(false).when(aquatic).isLand();
        doReturn(1D).when(region).getShoreHeight(4D, 7D);
        doReturn(0.5D).when(region).getShoreHeightMin();
        doReturn(1.5D).when(region).getShoreHeightMax();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                66D,
                aquatic,
                region,
                4D,
                7D,
                63D,
                constant(land),
                constant(aquatic),
                constant(aquatic),
                constantSlope(0D)
        );

        assertSame(land, resolved);
    }

    @Test
    public void zeroShoreMinimumWidthLeavesTheVerticalBandAlone() {
        IrisBiome base = mock(IrisBiome.class);
        IrisBiome land = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(false).when(base).isLand();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();
        doReturn(0D).when(region).getShoreMinimumWidth();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                72D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(land),
                constant(base),
                constant(base),
                unsampledSlopes()
        );

        assertSame(land, resolved);
    }

    @Test
    public void shoreMinimumWidthWidensTheBandOnSteepGround() {
        IrisBiome base = mock(IrisBiome.class);
        IrisBiome shore = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();
        doReturn(3D).when(region).getShoreMinimumWidth();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                74D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(base),
                constant(base),
                constant(shore),
                constantSlope(9D)
        );

        assertSame(shore, resolved);
    }

    @Test
    public void shoreMinimumWidthDoesNothingOnFlatGround() {
        IrisBiome base = mock(IrisBiome.class);
        IrisBiome land = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(false).when(base).isLand();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();
        doReturn(3D).when(region).getShoreMinimumWidth();

        IrisBiome resolved = IrisComplex.resolveSurfaceBiome(
                67D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(land),
                constant(base),
                constant(base),
                constantSlope(0D)
        );

        assertSame(land, resolved);
    }

    @Test
    public void widenedBandStillLeavesDeepWaterAndHighGroundAlone() {
        IrisBiome base = mock(IrisBiome.class);
        IrisBiome sea = mock(IrisBiome.class);
        IrisBiome land = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        doReturn(false).when(base).isShore();
        doReturn(false).when(base).isLand();
        doReturn(false).when(base).isAquatic();
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();
        doReturn(3D).when(region).getShoreMinimumWidth();

        assertSame(sea, IrisComplex.resolveSurfaceBiome(
                60D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(land),
                constant(sea),
                constant(base),
                unsampledSlopes()
        ));
        assertSame(land, IrisComplex.resolveSurfaceBiome(
                200D,
                base,
                region,
                12D,
                18D,
                63D,
                constant(land),
                constant(sea),
                constant(base),
                unsampledSlopes()
        ));
    }

    @Test
    public void shoreBandTopTradesHorizontalWidthForHeightOnSlopes() {
        IrisRegion region = mock(IrisRegion.class);
        doReturn(3D).when(region).getShoreHeight(12D, 18D);
        doReturn(1D).when(region).getShoreHeightMin();
        doReturn(5D).when(region).getShoreHeightMax();
        doReturn(3D).when(region).getShoreMinimumWidth();

        assertEquals(66D, IrisComplex.shoreBandTop(67D, region, 12D, 18D, 63D, constantSlope(0D)), 0D);
        assertEquals(75D, IrisComplex.shoreBandTop(74D, region, 12D, 18D, 63D, constantSlope(9D)), 0D);
        assertEquals(75D, IrisComplex.shoreBandTop(74D, region, 12D, 18D, 63D, constantSlope(120D)), 0D);
        assertEquals(66D, IrisComplex.shoreBandTop(80D, region, 12D, 18D, 63D, constantSlope(120D)), 0D);
        assertEquals(66D, IrisComplex.shoreBandTop(64D, region, 12D, 18D, 63D, unsampledSlopes()), 0D);
    }

    private static ProceduralStream<Double> constantSlope(double slope) {
        return ProceduralStream.ofDouble((x, z) -> slope);
    }

    private static ProceduralStream<Double> unsampledSlopes() {
        return ProceduralStream.ofDouble((x, z) -> {
            throw new AssertionError("The shore band sampled the slope for a column that cannot be widened");
        });
    }

    private static ProceduralStream<IrisBiome> constant(IrisBiome biome) {
        @SuppressWarnings("unchecked")
        ProceduralStream<IrisBiome> stream = mock(ProceduralStream.class);
        doReturn(biome).when(stream).get(anyDouble(), anyDouble());
        return stream;
    }

    @Test
    public void regionShoreMinimumWidthDefaultsToZeroSoExistingPacksAreUnchanged() {
        assertEquals(0D, new IrisRegion().getShoreMinimumWidth(), 0D);
    }
}
