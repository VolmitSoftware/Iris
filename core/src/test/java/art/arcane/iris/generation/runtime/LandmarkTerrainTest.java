package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.image.IrisImageMapRotation;
import art.arcane.iris.generation.image.LandmarkPlanner;
import art.arcane.iris.generation.stream.ChunkFillableDoubleStream2D;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LandmarkTerrainTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void coastUsesUnderlyingTerrainAndAgreesAcrossChunkOrder() throws Exception {
        IrisSettings previous = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.platformName()).thenReturn("bukkit");
        IrisPlatforms.bind(platform);
        try (var blocks = mockStatic(B.class)) {
            NativeBlockState block = mock(NativeBlockState.class);
            when(block.isFluid()).thenReturn(true);
            blocks.when(() -> B.getState(anyString())).thenReturn(block);
            blocks.when(() -> B.getStateOrNull(anyString(), eq(false))).thenReturn(block);
            var pack = coast();
            var forward = sample(pack, -1, 0);
            var reverse = sample(pack, 0, -1);
            assertEquals(forward, reverse);
            assertEquals("90.0:chalk:cliff", forward.get("-2,0"));
            assertEquals("50.0:plain:base", forward.get("2,0"));
            assertEquals("70.0:plain:base", forward.get("-9,0"));
        } finally {
            IrisPlatforms.unbind();
            IrisServices.remove(PreservationRegistry.class);
            IrisSettings.settings = previous;
        }
    }

    private Map<String, String> sample(Path pack, int... chunks) {
        var data = IrisData.openRuntime(pack.toFile());
        Engine engine = mock(Engine.class, CALLS_REAL_METHODS);
        try {
            var dimension = data.getDimensionLoader().load("main");
            doReturn(data).when(engine).getData();
            doReturn(dimension).when(engine).getDimension();
            doReturn(384).when(engine).getHeight();
            doReturn(-64).when(engine).getMinHeight();
            doReturn(320).when(engine).getMaxHeight();
            doReturn(mock(EnginePlatformHooks.class)).when(engine).getPlatformHooks();
            doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
            IrisComplex complex = new IrisComplex(engine);
            doReturn(complex).when(engine).getComplex();
            try {
                Map<String, String> result = new TreeMap<>();
                for (int chunk : chunks) {
                    double[] heights = new double[256];
                    ((ChunkFillableDoubleStream2D) complex.getBaseTerrainHeightStream()).fillChunkDoubles(chunk * 16, 0, heights);
                    for (int index = 0; index < 256; index++) {
                        int x = chunk * 16 + (index & 15);
                        int z = index >> 4;
                        assertEquals(heights[index], complex.getNaturalHeightStream().getDouble(x, z), 0D);
                        result.put(x + "," + z, (heights[index] - 64) + ":" + complex.getTrueBiomeStream().get(x, z).getLoadKey()
                                + ":" + complex.getRegionStream().get(x, z).getLoadKey());
                    }
                }
                var images = complex.getImageMapRuntime();
                assertEquals(IrisImageMapRotation.DEG_90, images.landmarkAt(0, 0).transform().rotation());
                assertNull(images.landmarkAt(16, 0));
                return result;
            } finally {
                complex.close();
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void otherSeedsMoveSitesAndRivalGroupsCannotOverlap() throws Exception {
        var data = IrisData.openDatapackCompiler(coast().toFile());
        try {
            var dimension = data.getDimensionLoader().load("main");
            var group = dimension.getLandmarks().getFirst();
            group.setSpacing(4).setRadius(32);
            group.getProbes().clear();
            var other = data.getGson().fromJson(data.getGson().toJson(group), group.getClass()).setId("other");
            dimension.getLandmarks().add(other);
            var terrain = new LandmarkPlanner.Terrain() {
                public double height(int x, int z) { return 70; }
                public String biome(int x, int z) { return "plain"; }
                public boolean allows(int x, int z, int radius) { return true; }
            };
            var first = new LandmarkPlanner(dimension, data, 41, terrain);
            var second = new LandmarkPlanner(dimension, data, 42, terrain);
            var positions = positions(first);
            assertFalse(positions.isEmpty());
            assertNotEquals(positions, positions(second));
            java.util.Collections.reverse(dimension.getLandmarks());
            assertEquals(positions, positions(new LandmarkPlanner(dimension, data, 41, terrain)));
        } finally {
            data.close();
        }
    }

    private static Map<String, String> positions(LandmarkPlanner planner) {
        Map<String, String> result = new TreeMap<>();
        for (int cx = -20; cx <= 20; cx++) {
            for (int cz = -20; cz <= 20; cz++) {
                for (var site : planner.inChunk(cx, cz)) {
                    var origin = site.transform();
                    assertEquals(site.id(), planner.at(origin.x(), origin.z()).id());
                    String key = origin.x() + "," + origin.z();
                    if (result.put(key, site.id()) == null) {
                        for (var other : result.keySet()) {
                            if (key.equals(other)) continue;
                            int[] point = Arrays.stream(other.split(",")).mapToInt(Integer::parseInt).toArray();
                            assertTrue(Math.abs(point[0] - origin.x()) > 64 || Math.abs(point[1] - origin.z()) > 64);
                        }
                    }
                }
            }
        }
        return result;
    }

    private Path coast() throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        for (String folder : new String[]{"dimensions", "regions", "biomes", "images", "image-maps"}) {
            Files.createDirectories(pack.resolve(folder));
        }
        Files.writeString(pack.resolve("dimensions/main.json"), """
                {"regions":["base"],"landChance":1,"carvingEnabled":false,
                 "imageMaps":[{"key":"coast","map":"coast","application":"TERRAIN_HEIGHT"}],
                 "landmarks":[{"id":"cliff","spacing":1,"radius":7,"probes":[
                   {"z":4,"maxDepth":0,"biomes":["plain"],"targetY":70},{"z":-4,"minDepth":10}],
                   "variants":[{"imageMaps":[
                     {"key":"edge","map":"edge","application":"MASK"},
                     {"key":"height","map":"height","application":"TERRAIN_HEIGHT","masks":[{"map":"edge"}]},
                     {"key":"biome","map":"biome","application":"BIOME","masks":[{"map":"edge"}]},
                     {"key":"region","map":"region","application":"REGION","masks":[{"map":"edge"}]}
                   ]}]}]}
                """);
        Files.writeString(pack.resolve("regions/base.json"), "{\"landBiomes\":[\"plain\"]}");
        Files.writeString(pack.resolve("regions/cliff.json"), "{\"landBiomes\":[\"chalk\"]}");
        Files.writeString(pack.resolve("biomes/plain.json"), "{\"name\":\"Plain\"}");
        Files.writeString(pack.resolve("biomes/chalk.json"), "{\"name\":\"Chalk\"}");
        BufferedImage pixels = new BufferedImage(2, 1, BufferedImage.TYPE_BYTE_GRAY);
        pixels.setRGB(0, 0, 0xffffff);
        ImageIO.write(pixels, "png", pack.resolve("images/coast.png").toFile());
        Files.writeString(pack.resolve("image-maps/coast.json"), """
                {"source":"coast","origin":{"x":-1},"outOfBounds":"CLAMP","minimumHeight":50,"maximumHeight":70}
                """);
        pixels = new BufferedImage(1, 2, BufferedImage.TYPE_BYTE_GRAY);
        pixels.setRGB(0, 1, 0xffffff);
        ImageIO.write(pixels, "png", pack.resolve("images/edge.png").toFile());
        Files.writeString(pack.resolve("image-maps/edge.json"), """
                {"source":"edge","type":"GRAYSCALE_MASK","outOfBounds":"CLAMP"}
                """);
        Files.writeString(pack.resolve("image-maps/height.json"), """
                {"source":"edge","outOfBounds":"CLAMP","minimumHeight":70,"maximumHeight":90}
                """);
        pixels = new BufferedImage(1, 2, BufferedImage.TYPE_INT_RGB);
        pixels.setRGB(0, 1, 0xffffff);
        ImageIO.write(pixels, "png", pack.resolve("images/legend.png").toFile());
        String color = """
                {"source":"legend","type":"COLOR_MAP","outOfBounds":"CLAMP","colors":{"#000000":"%s","#FFFFFF":"%s"}}
                """;
        Files.writeString(pack.resolve("image-maps/biome.json"), color.formatted("plain", "chalk"));
        Files.writeString(pack.resolve("image-maps/region.json"), color.formatted("base", "cliff"));
        return pack;
    }
}
