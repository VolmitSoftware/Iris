package art.arcane.iris.generation.image;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.ProceduralTerrainHeightSampler;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import com.google.gson.Gson;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class IrisImageMapRuntimeTest {
    private static final double EPSILON = 0.0001D;

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void compilesHeightBindingsAndKeepsReloadSamplingDeterministic() throws Exception {
        File pack = temporaryFolder.newFolder("height-pack");
        writeMap(pack, "terrain", "terrain", grayscale(0, 255), new IrisImageMap()
                .setSource("terrain")
                .setType(IrisImageMapType.GRAYSCALE_HEIGHT)
                .setMinimumHeight(-64D)
                .setMaximumHeight(320D)
                .setOutOfBounds(IrisImageMapOutOfBounds.CLAMP));
        IrisDimension dimension = new IrisDimension();
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("terrain")
                .setMap("terrain")
                .setApplication(IrisImageMapApplication.TERRAIN_HEIGHT));

        Sample first = sample(pack, dimension);
        Sample second = sample(pack, dimension);

        assertEquals(0D, first.minimum(), EPSILON);
        assertEquals(384D, first.maximum(), EPSILON);
        assertEquals(first.minimum(), second.minimum(), 0D);
        assertEquals(first.maximum(), second.maximum(), 0D);
        assertEquals(first.hash(), second.hash());
    }

    @Test
    public void heightImagesRetainPixelDetailAfterProceduralLatticeSampling() throws Exception {
        File pack = temporaryFolder.newFolder("sampled-height-pack");
        writeMap(pack, "terrain", "terrain", grayscale(0, 255, 0, 255), new IrisImageMap()
                .setSource("terrain")
                .setType(IrisImageMapType.GRAYSCALE_HEIGHT)
                .setMinimumHeight(-64D)
                .setMaximumHeight(320D)
                .setOutOfBounds(IrisImageMapOutOfBounds.CLAMP));
        IrisDimension dimension = new IrisDimension();
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("terrain")
                .setMap("terrain")
                .setApplication(IrisImageMapApplication.TERRAIN_HEIGHT));
        ProceduralTerrainHeightSampler terrain = new ProceduralTerrainHeightSampler((x, z) -> x + 100D, 4);
        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            IrisImageMapRuntime runtime = IrisImageMapRuntime.compile(data, dimension, -64);
            for (int x = 0; x < 4; x++) {
                assertEquals(x % 2 == 0 ? 0D : 384D,
                        runtime.sampleTerrainHeight(x, 0D, terrain.sample(x, 0D)), EPSILON);
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void composesNamedMasksInDeclarationOrder() throws Exception {
        File pack = temporaryFolder.newFolder("mask-pack");
        writeMap(pack, "terrain", "terrain", grayscale(255), new IrisImageMap()
                .setSource("terrain")
                .setType(IrisImageMapType.GRAYSCALE_HEIGHT)
                .setMinimumHeight(-64D)
                .setMaximumHeight(320D));
        writeMap(pack, "weight", "weight", grayscale(128), new IrisImageMap()
                .setSource("weight")
                .setType(IrisImageMapType.GRAYSCALE_MASK));
        IrisImageMapMask mask = new IrisImageMapMask()
                .setMap("weight")
                .setOperation(IrisImageMapMaskOperation.MULTIPLY)
                .setThreshold(0D)
                .setFalloff(1D);
        IrisDimension dimension = new IrisDimension();
        dimension.setImageMaps(new KList<>());
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("terrain")
                .setMap("terrain")
                .setApplication(IrisImageMapApplication.TERRAIN_HEIGHT)
                .setMasks(new KList<>(mask)));
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("weight")
                .setMap("weight")
                .setApplication(IrisImageMapApplication.MASK));

        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            IrisImageMapRuntime runtime = IrisImageMapRuntime.compile(data, dimension, -64);
            double weight = 128D / 255D;
            double expected = 10D + ((384D - 10D) * weight);
            assertEquals(expected, runtime.sampleTerrainHeight(0D, 0D, 10D), EPSILON);
        } finally {
            data.close();
        }
    }

    @Test
    public void unloadsDecodedImageWhenApplicationValidationFails() throws Exception {
        File pack = temporaryFolder.newFolder("invalid-application-pack");
        writeMap(pack, "terrain", "terrain", grayscale(255), new IrisImageMap()
                .setSource("terrain")
                .setType(IrisImageMapType.GRAYSCALE_HEIGHT));
        IrisDimension dimension = new IrisDimension();
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("terrain")
                .setMap("terrain")
                .setApplication(IrisImageMapApplication.BIOME));

        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            assertThrows(IrisImageMapValidationException.class,
                    () -> IrisImageMapRuntime.compile(data, dimension, -64));
            assertEquals(0L, data.getImageLoader().getSize());
        } finally {
            data.close();
        }
    }

    @Test
    public void mappedRegionsWithTheSameContentStayApart() throws Exception {
        File pack = temporaryFolder.newFolder("region-pack");
        Files.createDirectories(pack.toPath().resolve("regions"));
        for (String region : List.of("west", "east")) {
            Files.writeString(pack.toPath().resolve("regions/" + region + ".json"), "{\"name\": \"Twin\"}");
        }
        BufferedImage halves = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        halves.setRGB(1, 0, 0xFFFFFF);
        writeMap(pack, "twins", "twins", halves, new IrisImageMap()
                .setSource("twins")
                .setType(IrisImageMapType.COLOR_MAP)
                .setColors(new KMap<String, String>().qput("#000000", "west").qput("#FFFFFF", "east"))
                .setOutOfBounds(IrisImageMapOutOfBounds.CLAMP));
        IrisDimension dimension = new IrisDimension();
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("twins")
                .setMap("twins")
                .setApplication(IrisImageMapApplication.REGION));
        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            IrisImageMapRuntime runtime = IrisImageMapRuntime.compile(data, dimension, -64);
            assertEquals(Set.of("west", "east"), runtime.getMappedRegions().stream().map(IrisRegion::getLoadKey).collect(Collectors.toSet()));
            assertEquals("west", runtime.sampleRegion(-1D, 0D).getLoadKey());
            assertEquals("east", runtime.sampleRegion(1D, 0D).getLoadKey());
        } finally {
            data.close();
        }
    }

    @Test
    public void bindingsOfOneMapShareItsPixelsWhenCompiledInParallel() throws Exception {
        File pack = heightPack("parallel-pack", 0, 255);
        IrisDimension dimension = heightDimension();
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("copy")
                .setMap("terrain")
                .setApplication(IrisImageMapApplication.CUSTOM));
        IrisData data = IrisData.openDatapackCompiler(pack);
        int workers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            CyclicBarrier start = new CyclicBarrier(workers);
            List<Future<IrisImageMapRuntime>> pending = new ArrayList<>();
            for (int worker = 0; worker < workers; worker++) {
                pending.add(pool.submit(() -> {
                    start.await(10L, TimeUnit.SECONDS);
                    return IrisImageMapRuntime.compile(data, dimension, -64);
                }));
            }
            CompiledIrisImageMap shared = pending.getFirst().get(10L, TimeUnit.SECONDS).getCompiled("terrain");
            for (Future<IrisImageMapRuntime> runtime : pending) {
                assertSame(shared, runtime.get(10L, TimeUnit.SECONDS).getCompiled("terrain"));
                assertSame(shared, runtime.get(10L, TimeUnit.SECONDS).getCompiled("copy"));
            }
            assertEquals(0L, data.getImageLoader().getSize());
        } finally {
            pool.shutdownNow();
            data.close();
        }
    }

    @Test
    public void loadedPackDoesNotKeepPixelsNobodySamples() throws Exception {
        IrisData data = IrisData.openDatapackCompiler(heightPack("released-pack", 0, 255));
        try {
            WeakReference<CompiledIrisImageMap> released =
                    new WeakReference<>(IrisImageMapRuntime.compile(data, heightDimension(), -64).getCompiled("terrain"));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10L);
            while (released.get() != null && System.nanoTime() < deadline) {
                System.gc();
                Thread.sleep(10L);
            }

            assertNull(released.get());
            assertEquals(384D, IrisImageMapRuntime.compile(data, heightDimension(), -64)
                    .sampleTerrainHeight(1D, 0D, 25D), EPSILON);
        } finally {
            data.close();
        }
    }

    @Test
    public void reloadedPackReadsTheChangedImage() throws Exception {
        File pack = heightPack("changed-pack", 0, 255);
        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            IrisImageMapRuntime before = IrisImageMapRuntime.compile(data, heightDimension(), -64);
            ImageIO.write(grayscale(255, 0), "png", new File(pack, "images/terrain.png"));
            data.dump();
            IrisImageMapRuntime after = IrisImageMapRuntime.compile(data, heightDimension(), -64);

            assertNotSame(before.getCompiled("terrain"), after.getCompiled("terrain"));
            assertEquals(384D, before.sampleTerrainHeight(1D, 0D, 25D), EPSILON);
            assertEquals(0D, after.sampleTerrainHeight(1D, 0D, 25D), EPSILON);
        } finally {
            data.close();
        }
    }

    private File heightPack(String name, int... samples) throws Exception {
        File pack = temporaryFolder.newFolder(name);
        writeMap(pack, "terrain", "terrain", grayscale(samples), new IrisImageMap()
                .setSource("terrain")
                .setType(IrisImageMapType.GRAYSCALE_HEIGHT)
                .setMinimumHeight(-64D)
                .setMaximumHeight(320D)
                .setOutOfBounds(IrisImageMapOutOfBounds.CLAMP));
        return pack;
    }

    private IrisDimension heightDimension() {
        IrisDimension dimension = new IrisDimension();
        dimension.getImageMaps().add(new IrisImageMapBinding()
                .setKey("terrain")
                .setMap("terrain")
                .setApplication(IrisImageMapApplication.TERRAIN_HEIGHT));
        return dimension;
    }

    private Sample sample(File pack, IrisDimension dimension) {
        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            IrisImageMapRuntime runtime = IrisImageMapRuntime.compile(data, dimension, -64);
            CompiledIrisImageMap compiled = runtime.getCompiled("terrain");
            return new Sample(
                    runtime.sampleTerrainHeight(0D, 0D, 25D),
                    runtime.sampleTerrainHeight(1D, 0D, 25D),
                    compiled.getContentHash()
            );
        } finally {
            data.close();
        }
    }

    private void writeMap(
            File pack,
            String mapKey,
            String imageKey,
            BufferedImage image,
            IrisImageMap map
    ) throws Exception {
        File images = new File(pack, "images");
        File maps = new File(pack, "image-maps");
        Files.createDirectories(images.toPath());
        Files.createDirectories(maps.toPath());
        ImageIO.write(image, "png", new File(images, imageKey + ".png"));
        Files.writeString(
                new File(maps, mapKey + ".json").toPath(),
                new Gson().toJson(map),
                StandardCharsets.UTF_8
        );
    }

    private BufferedImage grayscale(int... samples) {
        BufferedImage image = new BufferedImage(samples.length, 1, BufferedImage.TYPE_BYTE_GRAY);
        for (int x = 0; x < samples.length; x++) {
            image.getRaster().setSample(x, 0, 0, samples[x]);
        }
        return image;
    }

    private record Sample(double minimum, double maximum, String hash) {
    }
}
