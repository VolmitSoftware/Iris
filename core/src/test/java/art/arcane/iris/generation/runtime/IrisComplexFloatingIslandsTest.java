package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisComplexFloatingIslandsTest {
    private static final String GROUND = "\"generators\":[{\"generator\":\"flat\",\"min\":10,\"max\":10}]";
    private static final String PLAIN = "{" + GROUND + "}";
    private static final String ISLANDS = "{" + GROUND + ",\"floatingChildBiomes\":[{}]}";
    private static final int AREA = 12;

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
    public void regionsWithoutIslandsAnswerWithoutHeightsOrRivers() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), null, null);
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            AtomicInteger heights = countHeights(fixture, HydrologyFixture.NATURAL);
            for (int chunkX = -AREA; chunkX < AREA; chunkX++) {
                for (int chunkZ = -AREA; chunkZ < AREA; chunkZ++) {
                    assertFalse(fixture.complex.hasFloatingIslands(chunkX, chunkZ));
                }
            }
            assertEquals(0, heights.get());
            assertEquals(0, fixture.hydrology.windowCalls.get());
        }
    }

    @Test(timeout = 120_000L)
    public void landWithoutIslandsNextToIslandsNeedsNoHeightsOrRivers() throws Exception {
        Path pack = islandPack("{\"landBiomes\":[\"plain\",\"isles\"],\"landBiomeZoom\":0.5}");
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            AtomicInteger heights = countHeights(fixture, HydrologyFixture.NATURAL);
            int without = 0;
            int with = 0;
            for (int chunkX = -AREA; chunkX < AREA; chunkX++) {
                for (int chunkZ = -AREA; chunkZ < AREA; chunkZ++) {
                    boolean based = false;
                    for (int index = 0; index < 256; index++) {
                        based |= carries(fixture.complex.getBaseBiomeStream().get((chunkX << 4) + (index & 15), (chunkZ << 4) + (index >> 4)));
                    }
                    int before = heights.get();
                    boolean islands = fixture.complex.hasFloatingIslands(chunkX, chunkZ);
                    if (based) {
                        with++;
                        assertTrue(islands);
                    } else {
                        without++;
                        assertFalse(islands);
                        assertEquals(before, heights.get());
                    }
                }
            }
            assertTrue(with > 0);
            assertTrue(without > 0);
        }
    }

    @Test(timeout = 120_000L)
    public void theAnswerIsThatOfTheTrueBiomes() throws Exception {
        assertAnswersLikeTheTrueBiomes(islandPack("{\"landBiomes\":[\"plain\",\"isles\"],\"seaBiomes\":[\"ocean\"],\"shoreBiomes\":[\"beach\"],\"landBiomeZoom\":0.5}"));
        Path islandsOnTheShore = islandPack("{\"landBiomes\":[\"plain\"],\"seaBiomes\":[\"ocean\"],\"shoreBiomes\":[\"isles\"]}");
        assertAnswersLikeTheTrueBiomes(islandsOnTheShore);
        Path islandsAtSea = islandPack("{\"landBiomes\":[\"plain\"],\"seaBiomes\":[\"isles\"],\"shoreBiomes\":[\"beach\"]}");
        assertAnswersLikeTheTrueBiomes(islandsAtSea);
        Path islandsBelowAParent = islandPack("{\"landBiomes\":[\"parent\"],\"seaBiomes\":[\"ocean\"],\"shoreBiomes\":[\"beach\"]}");
        Files.writeString(islandsBelowAParent.resolve("biomes/parent.json"), "{" + GROUND + ",\"children\":[\"isles\",\"plain\"],\"childShrinkFactor\":4}");
        assertAnswersLikeTheTrueBiomes(islandsBelowAParent);
    }

    @Test(timeout = 120_000L)
    public void riverShoresCanCarryIslands() throws Exception {
        Path pack = islandPack("{\"landBiomes\":[\"plain\"],\"hydrologyPolicy\":{\"shoreBiomes\":[\"isles\"]}}");
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            int with = 0;
            for (int chunkX = 0; chunkX < 4; chunkX++) {
                for (int chunkZ = 0; chunkZ < 4; chunkZ++) {
                    boolean expected = trueBiomesCarryIslands(fixture.complex, chunkX, chunkZ);
                    assertEquals(expected, fixture.complex.hasFloatingIslands(chunkX, chunkZ));
                    with += expected ? 1 : 0;
                }
            }
            ChunkWaterRaster raster = fixture.hydrology.runtime.raster(0, 0);
            assertFalse(raster.empty());
            assertTrue(with > 0);
        }
    }

    private static void assertAnswersLikeTheTrueBiomes(Path pack) {
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            int sea = fixture.engine.getDimension().getFluidHeight();
            fixture.complex.setNaturalHeightStream(ProceduralStream.ofDouble((x, z) -> sea + 12D * Math.sin(x / 23D) + 9D * Math.cos(z / 31D)));
            boolean[] answers = new boolean[4 * AREA * AREA];
            for (int index = 0; index < answers.length; index++) {
                answers[index] = fixture.complex.hasFloatingIslands(index % (2 * AREA) - AREA, index / (2 * AREA) - AREA);
            }
            int with = 0;
            for (int index = 0; index < answers.length; index++) {
                int chunkX = index % (2 * AREA) - AREA;
                int chunkZ = index / (2 * AREA) - AREA;
                assertEquals(chunkX + "," + chunkZ, trueBiomesCarryIslands(fixture.complex, chunkX, chunkZ), answers[index]);
                with += answers[index] ? 1 : 0;
            }
            assertTrue(with > 0);
            assertTrue(with < answers.length);
        }
    }

    private static boolean trueBiomesCarryIslands(IrisComplex complex, int chunkX, int chunkZ) {
        for (int index = 0; index < 256; index++) {
            if (carries(complex.getTrueBiomeStream().get((chunkX << 4) + (index & 15), (chunkZ << 4) + (index >> 4)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean carries(IrisBiome biome) {
        return !biome.getFloatingChildBiomes().isEmpty();
    }

    private static AtomicInteger countHeights(HydrologyFixture fixture, double height) {
        AtomicInteger heights = new AtomicInteger();
        fixture.complex.setNaturalHeightStream(ProceduralStream.ofDouble((x, z) -> {
            heights.incrementAndGet();
            return height;
        }));
        return heights;
    }

    private Path islandPack(String region) throws IOException {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), null, null);
        Files.writeString(pack.resolve("regions/plain.json"), region);
        Files.writeString(pack.resolve("biomes/isles.json"), ISLANDS);
        Files.writeString(pack.resolve("biomes/ocean.json"), PLAIN);
        Files.writeString(pack.resolve("biomes/beach.json"), PLAIN);
        return pack;
    }
}
