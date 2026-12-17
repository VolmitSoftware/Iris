package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisComplexWetlandSurfaceTest {
    private static final double FLUID = 63D;
    private static final double BAND_TOP = 66D;
    private static final double X = 12D;
    private static final double Z = 18D;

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

    @Test
    public void surfaceFloorSumsTheMinimumOfEveryDistinctGeneratorLink() {
        IrisBiome biome = biome("swamp", link("rolling", -2, 1), link("detail", -1, 1));
        assertEquals(-3, biome.getSurfaceFloorOffset());

        IrisBiome duplicated = biome("dup", link("rolling", -9, 1), link("rolling", -2, 1), link(" ", -40, 0), link("detail", -1, 1));
        assertEquals("a repeated key counts once, last link wins, like getGenLinkMin", -3, duplicated.getSurfaceFloorOffset());
        assertEquals(duplicated.getGenLinkMin("rolling") + duplicated.getGenLinkMin("detail"),
                duplicated.getSurfaceFloorOffset(), 0D);

        assertEquals("the default single link is flat at fluid height", 0, new IrisBiome().getSurfaceFloorOffset());
        assertEquals(0, biome("bare").getSurfaceFloorOffset());
    }

    @Test
    public void surfaceFloorIsComputedOnce() {
        IrisBiome biome = biome("swamp", link("rolling", -3, 2));
        assertEquals(-3, biome.getSurfaceFloorOffset());
        biome.getGenerators().add(link("deep", -20, 0));
        assertEquals(-3, biome.getSurfaceFloorOffset());
    }

    @Test
    public void wetlandKeepsItsBiomeFromItsFloorUpwardWithShoreAndSeaBiomesDefined() {
        IrisBiome wetland = biome("swamp", link("rolling", -2, 1), link("detail", -1, 1));
        IrisBiome land = biome("plains", link("rolling", 4, 20));
        IrisBiome sea = sea("ocean");
        IrisBiome shore = shore("beach");
        IrisRegion region = region();

        for (double height = FLUID - 3.5D; height <= FLUID + 30D; height += 0.125D) {
            assertSame("height " + height, wetland, resolve(height, wetland, region, land, sea, shore));
        }
        for (double height : new double[]{FLUID - 3.5001D, FLUID - 3.75D, FLUID - 4D, FLUID - 10D, 0D}) {
            assertSame("height " + height, sea, resolve(height, wetland, region, land, sea, shore));
        }
    }

    @Test
    public void wetlandSeamFollowsTheRoundedTopBlock() {
        IrisBiome wetland = biome("swamp", link("rolling", -3, 2));
        IrisBiome sea = sea("ocean");
        IrisRegion region = region();
        assertSame(wetland, resolve(60D, wetland, region, wetland, sea, shore("beach")));
        assertSame("tops out at Y 60, the floor", wetland, resolve(59.5D, wetland, region, wetland, sea, shore("beach")));
        assertSame("tops out at Y 59, one block under the floor", sea, resolve(59.49D, wetland, region, wetland, sea, shore("beach")));
        assertFalse(IrisComplex.belowSurfaceFloor(59.5D, wetland, FLUID));
        assertTrue(IrisComplex.belowSurfaceFloor(59.49D, wetland, FLUID));
    }

    @Test
    public void wetlandBelowItsFloorWithoutSeaBiomesKeepsItsBiomeButIsFlaggedBelowTheFloor() {
        IrisBiome wetland = biome("swamp", link("rolling", -3, 2));
        IrisRegion region = region();
        for (double height = 20D; height < FLUID - 3.5D; height += 0.25D) {
            assertSame("height " + height, wetland,
                    resolve(height, wetland, region, constant(wetland), IrisComplex.NO_BIOMES, IrisComplex.NO_BIOMES));
            assertTrue("height " + height, IrisComplex.belowSurfaceFloor(height, wetland, FLUID));
        }
        for (double height = FLUID - 3.5D; height <= FLUID + 10D; height += 0.25D) {
            assertSame("height " + height, wetland,
                    resolve(height, wetland, region, constant(wetland), IrisComplex.NO_BIOMES, IrisComplex.NO_BIOMES));
            assertFalse("height " + height, IrisComplex.belowSurfaceFloor(height, wetland, FLUID));
        }
    }

    @Test
    public void onlyLandBiomesWithANegativeFloorAreEverFlagged() {
        IrisBiome dry = biome("plains", link("rolling", 0, 12));
        IrisBiome deepSea = sea("ocean");
        deepSea.getGenerators().add(link("rolling", -30, -5));
        IrisBiome lowShore = shore("beach");
        lowShore.getGenerators().add(link("rolling", -2, 1));
        for (double height = 0D; height <= 90D; height += 0.5D) {
            assertFalse(IrisComplex.belowSurfaceFloor(height, dry, FLUID));
            assertFalse(IrisComplex.belowSurfaceFloor(height, deepSea, FLUID));
            assertFalse(IrisComplex.belowSurfaceFloor(height, lowShore, FLUID));
        }
        assertFalse(IrisComplex.belowSurfaceFloor(10D, null, FLUID));
    }

    @Test
    public void landBiomeWithAFloorAtOrAboveFluidKeepsTheHeightRule() {
        for (IrisBiome land : new IrisBiome[]{biome("plains", link("rolling", 0, 12)), biome("hills", link("rolling", 2, 40))}) {
            IrisBiome other = biome("forest", link("rolling", 4, 20));
            IrisBiome sea = sea("ocean");
            IrisBiome shore = shore("beach");
            IrisRegion region = region();
            for (double height = 0D; height <= 90D; height += 0.25D) {
                IrisBiome expected = height < FLUID - 1 ? sea : height <= BAND_TOP ? shore : land;
                assertSame(land.getLoadKey() + " at " + height, expected, resolve(height, land, region, other, sea, shore));
                assertSame(land.getLoadKey() + " at " + height, land,
                        resolve(height, land, region, constant(other), IrisComplex.NO_BIOMES, IrisComplex.NO_BIOMES));
            }
        }
    }

    @Test
    public void seaAndShoreBasesKeepTheHeightRule() {
        IrisBiome land = biome("plains", link("rolling", 4, 20));
        IrisBiome sea = sea("ocean");
        sea.getGenerators().add(link("rolling", -30, -2));
        IrisBiome otherSea = sea("deep");
        IrisBiome shore = shore("beach");
        shore.getGenerators().add(link("rolling", -3, 1));
        IrisBiome otherShore = shore("dune");
        IrisRegion region = region();
        for (double height = 0D; height <= 90D; height += 0.25D) {
            IrisBiome seaExpected = height < FLUID - 1 ? sea : height <= BAND_TOP ? otherShore : land;
            assertSame("sea at " + height, seaExpected, resolve(height, sea, region, land, otherSea, otherShore));
            IrisBiome shoreExpected = height < FLUID ? otherSea : height <= BAND_TOP ? shore : land;
            assertSame("shore at " + height, shoreExpected, resolve(height, shore, region, land, otherSea, otherShore));
        }
    }

    @Test
    public void childBiomeUsesItsOwnGeneratorsForTheFloor() {
        IrisBiome wetParent = biome("swamp", link("rolling", -3, 2));
        IrisBiome dryChild = biome("swamp_meadow");
        wetParent.getChildren().add(IrisBiomeEntry.plain("swamp_meadow"));
        IrisBiome sea = sea("ocean");
        IrisRegion region = region();
        assertEquals(0, dryChild.getSurfaceFloorOffset());
        assertSame("a child without links of its own is flat at fluid height, so it is no wetland",
                sea, resolve(FLUID - 2D, dryChild, region, wetParent, sea, shore("beach")));

        IrisBiome dryParent = biome("plains", link("rolling", 0, 12));
        IrisBiome wetChild = biome("marsh", link("rolling", -4, 1));
        dryParent.getChildren().add(IrisBiomeEntry.plain("marsh"));
        assertSame(wetChild, resolve(FLUID - 4D, wetChild, region, dryParent, sea, shore("beach")));
    }

    @Test(timeout = 120_000L)
    public void hydrologyShoreBandLeavesAWetlandBaseAlone() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), "{\"shoreBiomes\":[\"sand\"]}", null);
        Files.writeString(pack.resolve("biomes/plain.json"), "{\"generators\":[{\"generator\":\"flat\",\"min\":-3,\"max\":2}]}");
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            int shoreColumns = 0;
            for (int chunkX = 0; chunkX < 4; chunkX++) {
                for (int chunkZ = 0; chunkZ < 4; chunkZ++) {
                    ChunkWaterRaster raster = fixture.hydrology.runtime.raster(chunkX, chunkZ);
                    for (int index = 0; index < 256; index++) {
                        int localX = index & 15;
                        int localZ = index >> 4;
                        if (!raster.empty() && raster.shoreDistance(localX, localZ) >= 1 && raster.shoreDistance(localX, localZ) <= 6) {
                            shoreColumns++;
                        }
                        IrisBiome biome = fixture.complex.getTrueBiomeStream().get((chunkX << 4) + localX, (chunkZ << 4) + localZ);
                        assertEquals("plain", biome.getLoadKey());
                    }
                }
            }
            assertTrue(shoreColumns > 0);
        }
    }

    @Test(timeout = 120_000L)
    public void complexKeepsAWetlandInsideItsRangeAgainstARegionSeaBiome() throws Exception {
        Path pack = wetlandPack(temporaryFolder.newFolder().toPath(), 88, "{\"landBiomes\":[\"plain\"],\"seaBiomes\":[\"ocean\"]}");
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            assertEquals(152, fixture.engine.getDimension().getFluidHeight());
            int checked = 0;
            for (int x = 0; x < 64; x++) {
                for (int z = 0; z < 64; z++) {
                    if (fixture.complex.getWaterRoleStream().get(x, z) != WaterRole.NONE) {
                        continue;
                    }
                    checked++;
                    assertEquals("plain", fixture.complex.getTrueBiomeStream().get(x, z).getLoadKey());
                    assertFalse(fixture.complex.belowSurfaceFloor(x, z));
                }
            }
            assertTrue(checked > 0);
        }
    }

    @Test(timeout = 120_000L)
    public void complexFlagsAWetlandColumnBelowItsFloorWhenTheRegionHasNoSeaBiome() throws Exception {
        Path pack = wetlandPack(temporaryFolder.newFolder().toPath(), 90, "{\"landBiomes\":[\"plain\"]}");
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            assertEquals(154, fixture.engine.getDimension().getFluidHeight());
            int checked = 0;
            for (int x = 0; x < 64; x++) {
                for (int z = 0; z < 64; z++) {
                    if (fixture.complex.getWaterRoleStream().get(x, z) != WaterRole.NONE) {
                        continue;
                    }
                    checked++;
                    assertEquals("plain", fixture.complex.getTrueBiomeStream().get(x, z).getLoadKey());
                    assertTrue(fixture.complex.belowSurfaceFloor(x, z));
                }
            }
            assertTrue(checked > 0);
        }
    }

    private static Path wetlandPack(Path root, int fluidHeight, String region) throws Exception {
        Path pack = HydrologyFixture.pack(root, null, null);
        Files.writeString(pack.resolve("dimensions/main.json"), """
                {"regions":["plain"],"landChance":1,"fluidHeight":%d,"carvingEnabled":false}
                """.formatted(fluidHeight));
        Files.writeString(pack.resolve("regions/plain.json"), region);
        Files.writeString(pack.resolve("biomes/plain.json"), "{\"generators\":[{\"generator\":\"flat\",\"min\":-3,\"max\":2}]}");
        Files.writeString(pack.resolve("biomes/ocean.json"), "{\"generators\":[{\"generator\":\"flat\",\"min\":-20,\"max\":-10}]}");
        return pack;
    }

    private static IrisBiome resolve(double height, IrisBiome base, IrisRegion region, IrisBiome land, IrisBiome sea, IrisBiome shore) {
        return resolve(height, base, region, constant(land), constant(sea), constant(shore));
    }

    private static IrisBiome resolve(double height, IrisBiome base, IrisRegion region, ProceduralStream<IrisBiome> land,
                                     ProceduralStream<IrisBiome> sea, ProceduralStream<IrisBiome> shore) {
        return IrisComplex.resolveSurfaceBiome(height, base, region, X, Z, FLUID, land, sea, shore,
                ProceduralStream.ofDouble((x, z) -> 0D));
    }

    private static IrisRegion region() {
        IrisRegion region = mock(IrisRegion.class);
        doReturn(BAND_TOP - FLUID).when(region).getShoreHeight(X, Z);
        doReturn(BAND_TOP - FLUID).when(region).getShoreHeightMin();
        doReturn(BAND_TOP - FLUID).when(region).getShoreHeightMax();
        doReturn(0D).when(region).getShoreMinimumWidth();
        return region;
    }

    private static IrisBiome biome(String key, IrisBiomeGeneratorLink... links) {
        IrisBiome biome = new IrisBiome();
        biome.setLoadKey(key);
        biome.setGenerators(new KList<>(links));
        return biome;
    }

    private static IrisBiome sea(String key) {
        return biome(key).withInferredType(InferredType.SEA);
    }

    private static IrisBiome shore(String key) {
        return biome(key).withInferredType(InferredType.SHORE);
    }

    private static IrisBiomeGeneratorLink link(String generator, int min, int max) {
        IrisBiomeGeneratorLink link = new IrisBiomeGeneratorLink();
        link.setGenerator(generator);
        link.setMin(min);
        link.setMax(max);
        return link;
    }

    private static ProceduralStream<IrisBiome> constant(IrisBiome biome) {
        @SuppressWarnings("unchecked")
        ProceduralStream<IrisBiome> stream = mock(ProceduralStream.class);
        doReturn(biome).when(stream).get(anyDouble(), anyDouble());
        return stream;
    }
}
