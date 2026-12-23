package art.arcane.iris.probe.cave.view;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes the few assets a test needs in the layout of a client jar. */
final class FakeClientJar implements AutoCloseable {
    static final String CUBE = """
            {"elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
              "down": {"texture": "#all"}, "up": {"texture": "#all"}, "north": {"texture": "#all"},
              "south": {"texture": "#all"}, "west": {"texture": "#all"}, "east": {"texture": "#all"}}}]}""";

    private final ZipOutputStream zip;

    FakeClientJar(File file) throws IOException {
        zip = new ZipOutputStream(new FileOutputStream(file));
        json("models/block/cube", CUBE);
    }

    FakeClientJar json(String path, String content) throws IOException {
        return write(path + ".json", content.getBytes(StandardCharsets.UTF_8));
    }

    /** A 16x16 texture of 256 pixels, or of one colour. */
    FakeClientJar texture(String name, int... argb) throws IOException {
        int[] pixels = argb.length == 1 ? new int[256] : argb;
        if (argb.length == 1) {
            Arrays.fill(pixels, argb[0]);
        }
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 16, 16, pixels, 0, 16);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        return write("textures/block/" + name + ".png", png.toByteArray());
    }

    FakeClientJar plainBlock(String name, int argb) throws IOException {
        return texture(name, argb).json("blockstates/" + name, "{\"variants\": {\"\": {\"model\": \"block/" + name + "\"}}}")
                .json("models/block/" + name, "{\"parent\": \"block/cube\", \"textures\": {\"all\": \"block/" + name + "\"}}");
    }

    private FakeClientJar write(String path, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry("assets/minecraft/" + path));
        zip.write(content);
        zip.closeEntry();
        return this;
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }
}
