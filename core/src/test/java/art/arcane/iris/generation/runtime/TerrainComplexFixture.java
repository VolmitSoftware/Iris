package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.stream.ChunkFillableDoubleStream2D;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.rules.ExternalResource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** A real terrain graph over a small pack, inside a mocked engine. */
final class TerrainComplexFixture implements AutoCloseable {
    static final double FLUID_HEIGHT = 127D;

    private final Engine engine = mock(Engine.class, CALLS_REAL_METHODS);
    private final IrisData data;
    private final IrisComplex complex;

    TerrainComplexFixture(Path pack) {
        this(pack, null);
    }

    TerrainComplexFixture(Path pack, String focus) {
        data = IrisData.openRuntime(pack.toFile());
        IrisDimension dimension = data.getDimensionLoader().load("main");
        EnginePlatformHooks hooks = mock(EnginePlatformHooks.class);
        when(hooks.isMainThread()).thenReturn(false);
        doReturn(data).when(engine).getData();
        doReturn(dimension).when(engine).getDimension();
        doReturn(focus == null ? null : data.getBiomeLoader().load(focus)).when(engine).getFocus();
        doReturn(384).when(engine).getHeight();
        doReturn(-64).when(engine).getMinHeight();
        doReturn(320).when(engine).getMaxHeight();
        doReturn(hooks).when(engine).getPlatformHooks();
        doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
        complex = new IrisComplex(engine);
        doReturn(complex).when(engine).getComplex();
    }

    IrisComplex complex() {
        return complex;
    }

    Engine engine() {
        return engine;
    }

    ChunkFillableDoubleStream2D baseHeights() {
        return (ChunkFillableDoubleStream2D) complex.getBaseTerrainHeightStream();
    }

    double height(int x, int z) {
        return complex.getBaseTerrainHeightStream().getDouble(x, z);
    }

    IrisBiome baseBiome(int x, int z) {
        return complex.getBaseBiomeStream().get(x, z);
    }

    DimensionTerrainContext stack(String dimension) {
        return DimensionTerrainContext.forStack(engine, data.getDimensionLoader().load(dimension));
    }

    double noise(String generator, int x, int z) {
        return noise(generator, engine.getSeedManager().getHeight(), x, z);
    }

    double noise(String generator, long heightSeed, int x, int z) {
        return data.getGeneratorLoader().load(generator).getHeight(complex.getPackRuntime(), x, z, heightSeed + 239945);
    }

    /** The height rule written out: every generator on its own, no caches and no shared lookups. */
    double ruleHeight(int step, int x, int z) {
        int west = Math.floorDiv(x, step) * step;
        int north = Math.floorDiv(z, step) * step;
        double eastward = (x - west) / (double) step;
        double southward = (z - north) / (double) step;
        double height = FLUID_HEIGHT;
        for (String key : data.getGeneratorLoader().getPossibleKeys()) {
            NoiseBounds northWest = ruleBounds(key, west, north);
            NoiseBounds northEast = ruleBounds(key, west + step, north);
            NoiseBounds southWest = ruleBounds(key, west, north + step);
            NoiseBounds southEast = ruleBounds(key, west + step, north + step);
            double low = M.lerp(M.lerp(northWest.min(), northEast.min(), eastward), M.lerp(southWest.min(), southEast.min(), eastward), southward);
            double high = M.lerp(M.lerp(northWest.max(), northEast.max(), eastward), M.lerp(southWest.max(), southEast.max(), eastward), southward);
            height += M.lerp(low, high, noise(key, x, z));
        }
        return Math.max(0D, Math.min(384D, height));
    }

    private NoiseBounds ruleBounds(String generator, int x, int z) {
        return data.getGeneratorLoader().load(generator).getInterpolator().interpolateBounds(x, z, (sampleX, sampleZ) -> {
            IrisBiome biome = baseBiome((int) sampleX, (int) sampleZ);
            return new NoiseBounds(biome.getGenLinkMin(generator), biome.getGenLinkMax(generator));
        });
    }

    /** Swaps the biomes and generators of a focused terrain for ones no pack holds. */
    void replaceBiomes(ProceduralStream<IrisBiome> stream, IrisBiome... biomes) throws ReflectiveOperationException {
        complex.setBaseBiomeStream(stream);
        TerrainGenerators terrain = TerrainGenerators.compile(List.of(biomes), FixedLink::find);
        replace("terrainGenerators", terrain);
        replace("baseHeights", new BaseHeights(terrain, generator -> complex.getPackRuntime(), new BaseHeights.Ground(
                engine.getSeedManager().getHeight(), engine.getDimension().getBiomeBoundsSamplingStep(), 1,
                FLUID_HEIGHT, engine.getHeight(), complex.getOverlayStream(), null), complex::sampleBounds));
    }

    private void replace(String field, Object value) throws ReflectiveOperationException {
        Field replaced = IrisComplex.class.getDeclaredField(field);
        replaced.setAccessible(true);
        replaced.set(complex, value);
    }

    @Override
    public void close() {
        complex.close();
        data.close();
        Mockito.framework().clearInlineMock(engine);
    }

    static void dimension(Path pack, String json) throws Exception {
        dimension(pack, "main", json);
    }

    static void dimension(Path pack, String key, String json) throws Exception {
        write(pack, "dimensions/" + key + ".json", json);
    }

    static void region(Path pack, String key, String json) throws Exception {
        write(pack, "regions/" + key + ".json", json);
    }

    static void generator(Path pack, String key, String json) throws Exception {
        write(pack, "generators/" + key + ".json", json);
    }

    static void biome(Path pack, String key, String generators, String extra) throws Exception {
        write(pack, "biomes/" + key + ".json", "{\"generators\":" + generators + extra + "}");
    }

    static String link(String generator, int min, int max) {
        return "{\"generator\":\"" + generator + "\",\"min\":" + min + ",\"max\":" + max + "}";
    }

    /** Two regions of small biomes whose generators share interpolators, overlap and leave gaps. */
    static void varied(Path pack) throws Exception {
        dimension(pack, """
                {"regions":["alpha","beta"],"landChance":0.55,"regionZoom":0.2,"biomeZoom":0.15,
                 "carvingEnabled":false}
                """);
        region(pack, "alpha",
                "{\"landBiomes\":[\"peaks\",\"meadow\",\"dunes\"],\"seaBiomes\":[\"sea\"],\"rarity\":1}");
        region(pack, "beta",
                "{\"landBiomes\":[\"meadow\",\"spires\"],\"seaBiomes\":[\"sea\"],\"rarity\":2}");
        blended(pack, "mountain", "BILINEAR_STARCAST_9", 52, 0.5D, """
                [{"style":{"style":"FRACTAL_SMOKE","zoom":1},"seed":3356}]""", "");
        blended(pack, "magnet", "BILINEAR_STARCAST_9", 52, 0.5D, """
                [{"style":{"style":"FRACTAL_SMOKE","zoom":0.6},"seed":911}]""", "");
        blended(pack, "plain", "BILINEAR_STARCAST_9", 12, 0.5D, """
                [{"style":{"style":"IRIS_DOUBLE","zoom":0.87,"fracture":{"style":"NOWHERE","zoom":0.195,"multiplier":18}},"seed":10056,"bezier":true}]""", "");
        blended(pack, "cliffs", "BILINEAR_STARCAST_9", 12, 0.5D, """
                [{"style":{"style":"GLOB","zoom":0.4,"exponent":0.7,"fracture":{"style":"NOWHERE","zoom":0.1,"multiplier":5}},"negative":true,"seed":10056}]""",
                ",\"cliffHeightMax\":80,\"cliffHeightMin\":35,\"cliffHeightGenerator\":{\"seed\":2348,\"style\":{\"style\":\"CELLULAR_HEIGHT\"},\"zoom\":0.4}");
        blended(pack, "dunes", "BILINEAR_STARCAST_9", 23, 1D, """
                [{"style":{"style":"SIMPLEX","zoom":2},"seed":77,"fracture":[{"style":{"style":"PERLIN"},"seed":5,"opacity":2.5}]}]""", "");
        blended(pack, "spikes", "STARCAST_12", 42, 0D, """
                [{"style":{"style":"CELLULAR","zoom":0.5},"seed":4}]""", "");
        biome(pack, "peaks", "[{\"generator\":\"mountain\",\"min\":40,\"max\":120},{\"generator\":\"spikes\",\"min\":0,\"max\":20}]",
                ",\"children\":[\"meadow\"],\"childShrinkFactor\":1.5");
        biome(pack, "meadow", "[{\"generator\":\"plain\",\"min\":2,\"max\":14},{\"generator\":\"cliffs\",\"min\":0,\"max\":9}]", "");
        biome(pack, "dunes", "[{\"generator\":\"dunes\",\"min\":3,\"max\":30},{\"generator\":\"magnet\",\"min\":-4,\"max\":6}]", "");
        biome(pack, "spires", "[{\"generator\":\"spikes\",\"min\":10,\"max\":60},{\"generator\":\"plain\",\"min\":1,\"max\":4}]", "");
        biome(pack, "sea", "[{\"generator\":\"mountain\",\"min\":-32,\"max\":-10}]", "");
    }

    private static void blended(Path pack, String key, String function, double scale, double detail,
                                  String composite, String extra) throws Exception {
        generator(pack, key, "{\"surfaceDetail\":" + detail
                + ",\"interpolator\":{\"function\":\"" + function + "\",\"horizontalScale\":" + scale + "}"
                + ",\"seed\":" + Math.abs(key.hashCode()) + ",\"composite\":" + composite.strip() + extra + "}");
    }

    private static void write(Path pack, String file, String json) throws Exception {
        Path target = pack.resolve(file);
        Files.createDirectories(target.getParent());
        Files.writeString(target, json);
    }

    static final class Platform extends ExternalResource {
        private IrisSettings previousSettings;
        private MockedStatic<B> blocks;
        private MockedStatic<IrisImageMapRuntime> imageRuntimes;

        @Override
        protected void before() {
            previousSettings = IrisSettings.settings;
            IrisSettings.settings = new IrisSettings();
            IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
            IrisPlatform platform = mock(IrisPlatform.class);
            when(platform.platformName()).thenReturn("bukkit");
            IrisPlatforms.bind(platform);
            NativeBlockState block = mock(NativeBlockState.class);
            when(block.isFluid()).thenReturn(true);
            blocks = mockStatic(B.class);
            blocks.when(() -> B.getState(anyString())).thenReturn(block);
            blocks.when(() -> B.getStateOrNull(anyString(), eq(false))).thenReturn(block);
            IrisImageMapRuntime images = mock(IrisImageMapRuntime.class);
            when(images.has(IrisImageMapApplication.BIOME)).thenReturn(false);
            when(images.sampleTerrainHeight(anyDouble(), anyDouble(), anyDouble()))
                    .thenAnswer(invocation -> invocation.<Double>getArgument(2));
            imageRuntimes = mockStatic(IrisImageMapRuntime.class);
            imageRuntimes.when(() -> IrisImageMapRuntime.compile(any(Engine.class))).thenReturn(images);
            imageRuntimes.when(() -> IrisImageMapRuntime.compile(any(IrisData.class), any(IrisDimension.class), anyInt())).thenReturn(images);
        }

        @Override
        protected void after() {
            if (imageRuntimes != null) {
                imageRuntimes.close();
            }
            if (blocks != null) {
                blocks.close();
            }
            IrisPlatforms.unbind();
            IrisServices.remove(PreservationRegistry.class);
            IrisSettings.settings = previousSettings;
        }
    }
}
