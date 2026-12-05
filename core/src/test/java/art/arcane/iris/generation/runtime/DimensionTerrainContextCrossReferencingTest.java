package art.arcane.iris.generation.runtime;

import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import art.arcane.iris.generation.cache.PreservationRegistry;

import static art.arcane.iris.testsupport.TestEngineEnvironment.withLiveEnvironment;
import static org.junit.Assert.assertEquals;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DimensionTerrainContextCrossReferencingTest {
    private static final int SAMPLE_SPAN = 1600;
    private static final int SAMPLE_STEP = 37;

    private final PlatformRegistries registries = mock(PlatformRegistries.class);

    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private IrisSettings previousSettings;

    @Before
    public void prepareRuntime() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.platformName()).thenReturn("bukkit");
        when(platform.registries()).thenReturn(registries);
        IrisPlatforms.bind(platform);
    }

    @After
    public void releaseRuntime() {
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void stackLayerFromAnotherDimensionKeepsItsTerrain() throws Exception {
        assertEquals(857995342971739321L, fingerprint("layer", true));
    }

    @Test
    public void upperDimensionKeepsItsTerrain() throws Exception {
        assertEquals(8845024931944797480L, fingerprint("layer", false));
    }

    @Test
    public void focusBiomeDimensionKeepsItsTerrain() throws Exception {
        assertEquals(8804989464158303119L, fingerprint("focused", true));
    }

    @Test
    public void focusRegionDimensionKeepsItsTerrain() throws Exception {
        assertEquals(1933260002131543180L, fingerprint("regional", true));
    }

    private long fingerprint(String dimensionKey, boolean stack) throws Exception {
        Path pack = pack();
        Engine engine = withLiveEnvironment(mock(Engine.class, CALLS_REAL_METHODS));
        IrisData data = IrisData.openRuntime(pack.toFile());
        try {
            NativeBlockState block = mock(NativeBlockState.class);
            when(registries.block(anyString())).thenReturn(block);
            when(registries.blockOrNull(anyString(), eq(false))).thenReturn(block);
            doReturn(data).when(engine).getData();
            doReturn(data.getDimensionLoader().load("main")).when(engine).getDimension();
            doReturn(384).when(engine).getHeight();
            doReturn(-64).when(engine).getMinHeight();
            doReturn(320).when(engine).getMaxHeight();
            doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
            IrisDimension dimension = data.getDimensionLoader().load(dimensionKey);
            DimensionTerrainContext context = stack
                    ? DimensionTerrainContext.forStack(engine, dimension)
                    : DimensionTerrainContext.forUpper(engine, dimension);
            return sample(context);
        } finally {
            data.close();
            Mockito.framework().clearInlineMock(engine);
        }
    }

    private static long sample(DimensionTerrainContext context) {
        long hash = 17L;
        for (int z = -SAMPLE_SPAN; z <= SAMPLE_SPAN; z += SAMPLE_STEP) {
            for (int x = -SAMPLE_SPAN; x <= SAMPLE_SPAN; x += SAMPLE_STEP) {
                hash = hash * 31L + Double.doubleToRawLongBits(context.getNormalTerrainHeight(x, z));
                hash = hash * 31L + Double.doubleToRawLongBits(context.getSlopeStream().getDouble(x, z));
                hash = hash * 31L + Double.doubleToRawLongBits(context.getFluidHeight(x, z));
                hash = hash * 31L + key(context.getBiome(x, z));
                hash = hash * 31L + key(context.getRegion(x, z));
                hash = hash * 31L + (context.getFluidBlock(x, z) == null ? 0 : 1);
            }
        }
        return hash;
    }

    private static int key(IrisBiome biome) {
        return biome == null ? 0 : biome.getLoadKey().hashCode();
    }

    private static int key(IrisRegion region) {
        return region == null ? 0 : region.getLoadKey().hashCode();
    }

    private Path pack() throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        for (String folder : new String[]{"dimensions", "regions", "biomes", "generators"}) {
            Files.createDirectories(pack.resolve(folder));
        }
        String layer = "\"regions\":[\"alpha\",\"beta\"],\"landChance\":0.55,\"regionZoom\":0.2,\"biomeZoom\":0.15,\"carvingEnabled\":false";
        Files.writeString(pack.resolve("dimensions/main.json"), "{" + layer + "}");
        Files.writeString(pack.resolve("dimensions/layer.json"), "{" + layer + ",\"fluidHeight\":40}");
        Files.writeString(pack.resolve("dimensions/focused.json"), "{" + layer + ",\"focus\":\"meadow\"}");
        Files.writeString(pack.resolve("dimensions/regional.json"), "{" + layer + ",\"focusRegion\":\"beta\"}");
        Files.writeString(pack.resolve("regions/alpha.json"),
                "{\"landBiomes\":[\"peaks\",\"meadow\"],\"seaBiomes\":[\"sea\"],\"shoreBiomes\":[\"beach\"],\"rarity\":1}");
        Files.writeString(pack.resolve("regions/beta.json"),
                "{\"landBiomes\":[\"meadow\",\"dunes\"],\"seaBiomes\":[\"sea\"],\"rarity\":2}");
        generator(pack, "mountain", "BILINEAR_STARCAST_9", 52, "[{\"style\":{\"style\":\"FRACTAL_SMOKE\",\"zoom\":1},\"seed\":3356}]");
        generator(pack, "plain", "BILINEAR_STARCAST_9", 12, "[{\"style\":{\"style\":\"SIMPLEX\",\"zoom\":0.87},\"seed\":10056}]");
        generator(pack, "dunes", "STARCAST_12", 23, "[{\"style\":{\"style\":\"SIMPLEX\",\"zoom\":2},\"seed\":77}]");
        biome(pack, "peaks", "[{\"generator\":\"mountain\",\"min\":40,\"max\":120}]", ",\"children\":[\"meadow\"]");
        biome(pack, "meadow", "[{\"generator\":\"plain\",\"min\":2,\"max\":14}]", "");
        biome(pack, "dunes", "[{\"generator\":\"dunes\",\"min\":3,\"max\":30},{\"generator\":\"plain\",\"min\":-4,\"max\":6}]", "");
        biome(pack, "beach", "[{\"generator\":\"plain\",\"min\":0,\"max\":3}]", "");
        biome(pack, "sea", "[{\"generator\":\"mountain\",\"min\":-32,\"max\":-10}]", "");
        return pack;
    }

    private static void generator(Path pack, String key, String function, double scale, String composite) throws Exception {
        Files.writeString(pack.resolve("generators/" + key + ".json"), "{\"interpolator\":{\"function\":\"" + function
                + "\",\"horizontalScale\":" + scale + "},\"seed\":" + Math.abs(key.hashCode()) + ",\"composite\":" + composite + "}");
    }

    private static void biome(Path pack, String key, String generators, String extra) throws Exception {
        Files.writeString(pack.resolve("biomes/" + key + ".json"), "{\"generators\":" + generators + extra + "}");
    }
}
