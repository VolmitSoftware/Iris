package art.arcane.iris.structure.object;

import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapOutOfBounds;
import art.arcane.iris.generation.image.IrisImageMapSampling;
import art.arcane.iris.generation.image.IrisImageMapType;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.Gson;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

import static org.junit.Assert.assertTrue;

/**
 * Every built-in warp style keeps each block within ceil(|multiplier| / 2) columns, the reach object bounds and
 * native structure protection reserve. Samples guard the range analysis; they do not prove it.
 */
public class PlacementWarpRangeTest {
    private static final int SAMPLES = 1500;
    private static final int COORDINATE_SPAN = 200_000;
    private static final int WORLD_FLOOR = -64;
    private static final int WORLD_HEIGHT = 384;
    private static final int IMAGE_SIZE = 8;
    private static final double[] MULTIPLIERS = {8, 5, -8, 3};

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void everyNoiseStyleStaysWithinTheWarpMargin() {
        PackRuntime runtime = PackRuntime.standalone(null);
        List<String> failures = new ArrayList<>();
        for (NoiseStyle style : NoiseStyle.values()) {
            for (Variant variant : variants(style)) {
                check(style + " " + variant.name(), variant.style().get().createNoCache(new RNG(style.ordinal()), runtime),
                        failures);
            }
            check(style + " octaves", new IrisGeneratorStyle(style).createForLayer(new RNG(style.ordinal()), runtime, 4),
                    failures);
        }
        assertTrue(String.join("\n", failures), failures.isEmpty());
    }

    @Test
    public void imageMapWarpsStayWithinTheWarpMargin() throws Exception {
        File pack = folder.newFolder("pack");
        BufferedImage checker = new BufferedImage(IMAGE_SIZE, IMAGE_SIZE, BufferedImage.TYPE_BYTE_GRAY);
        for (int x = 0; x < IMAGE_SIZE; x++) {
            for (int y = 0; y < IMAGE_SIZE; y++) {
                checker.getRaster().setSample(x, y, 0, (x + y) % 2 == 0 ? 0 : 255);
            }
        }
        File images = new File(pack, "images");
        Files.createDirectories(images.toPath());
        ImageIO.write(checker, "png", new File(images, "checker.png"));
        File maps = new File(pack, "image-maps");
        Files.createDirectories(maps.toPath());
        for (IrisImageMapSampling sampling : IrisImageMapSampling.values()) {
            IrisImageMap map = new IrisImageMap().setSource("checker").setType(IrisImageMapType.GRAYSCALE_HEIGHT)
                    .setSampling(sampling).setOutOfBounds(IrisImageMapOutOfBounds.CLAMP);
            Files.writeString(new File(maps, sampling.name().toLowerCase() + ".json").toPath(), new Gson().toJson(map),
                    StandardCharsets.UTF_8);
        }

        IrisData data = IrisData.openDatapackCompiler(pack);
        try {
            PackRuntime runtime = PackRuntime.standalone(data);
            List<String> failures = new ArrayList<>();
            for (IrisImageMapSampling sampling : IrisImageMapSampling.values()) {
                String key = sampling.name().toLowerCase();
                check(key, new IrisGeneratorStyle().setImageMap(key).createNoCache(new RNG(1L), runtime), failures);
                check(key + " exponent", new IrisGeneratorStyle().setImageMap(key).setExponent(3)
                        .createNoCache(new RNG(1L), runtime), failures);
                check(key + " cellular", new IrisGeneratorStyle().setImageMap(key).setCellularFrequency(2)
                        .createNoCache(new RNG(1L), runtime), failures);
            }
            assertTrue(String.join("\n", failures), failures.isEmpty());
        } finally {
            data.close();
        }
    }

    private static List<Variant> variants(NoiseStyle style) {
        return List.of(
                new Variant("plain", () -> new IrisGeneratorStyle(style)),
                new Variant("exponent 0.5", () -> new IrisGeneratorStyle(style).setExponent(0.5)),
                new Variant("exponent 3", () -> new IrisGeneratorStyle(style).setExponent(3)),
                new Variant("fracture", () -> new IrisGeneratorStyle(style)
                        .setFracture(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setMultiplier(40))),
                new Variant("cellular", () -> new IrisGeneratorStyle(style).setCellularFrequency(2)),
                new Variant("zoom", () -> new IrisGeneratorStyle(style).setZoom(0.05)));
    }

    private static void check(String label, CNG noise, List<String> failures) {
        Random random = new Random(label.hashCode());
        for (double multiplier : MULTIPLIERS) {
            PlacementWarp warp = new PlacementWarp(noise, multiplier);
            int margin = (int) Math.ceil(Math.abs(multiplier) / 2D);
            for (int sample = 0; sample < SAMPLES; sample++) {
                int column = random.nextInt(COORDINATE_SPAN) - COORDINATE_SPAN / 2;
                int y = random.nextInt(WORLD_HEIGHT) + WORLD_FLOOR;
                double exactX = random.nextDouble() * 16 - 8;
                double exactY = random.nextDouble() * 16 - 8;
                double exactZ = random.nextDouble() * 16 - 8;
                int x = warp.x(column, exactX, exactY, exactZ, column, y, column);
                int z = warp.z(column, exactX, exactY, exactZ, column, y, column);
                if (Math.abs(x - column) > margin || Math.abs(z - column) > margin) {
                    failures.add(label + " multiplier " + multiplier + " moved a block " + (x - column) + ", "
                            + (z - column) + " columns at " + column + ", " + y);
                    return;
                }
            }
        }
    }

    private record Variant(String name, Supplier<IrisGeneratorStyle> style) {
    }
}
