package art.arcane.iris.probe.cave.view;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Linear light per pixel, developed into an image at the end. */
final class Picture {
    private static final double KEY = 0.13D;
    private static final double WHITE = 5D;

    final int width;
    final int height;
    final float[] light;

    Picture(int width, int height) {
        this.width = width;
        this.height = height;
        this.light = new float[width * height * 3];
    }

    void add(int x, int y, float[] colour, float share) {
        int at = (y * width + x) * 3;
        light[at] += colour[0] * share;
        light[at + 1] += colour[1] * share;
        light[at + 2] += colour[2] * share;
    }

    /** Brightness that puts the middle of the picture at a readable grey. */
    double exposure(double least, double most) {
        double[] tones = new double[width * height / 7 + 1];
        int count = 0;
        for (int pixel = 0; pixel < width * height; pixel += 7) {
            double tone = luminance(light[pixel * 3], light[pixel * 3 + 1], light[pixel * 3 + 2]);
            if (tone > 1.0E-5D) {
                tones[count++] = tone;
            }
        }
        if (count == 0) {
            return 1D;
        }
        Arrays.sort(tones, 0, count);
        return Math.clamp(KEY / tones[count * 6 / 10], least, most);
    }

    BufferedImage develop(double exposure) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int pixel = 0; pixel < width * height; pixel++) {
            double red = light[pixel * 3] * exposure;
            double green = light[pixel * 3 + 1] * exposure;
            double blue = light[pixel * 3 + 2] * exposure;
            double tone = luminance(red, green, blue);
            double scale = (1D + tone / (WHITE * WHITE)) / (1D + tone);
            image.setRGB(pixel % width, pixel / width, encode(red * scale) << 16 | encode(green * scale) << 8 | encode(blue * scale));
        }
        return image;
    }

    private static double luminance(double red, double green, double blue) {
        return 0.2126D * red + 0.7152D * green + 0.0722D * blue;
    }

    private static int encode(double value) {
        double share = Math.clamp(value, 0D, 1D);
        double encoded = share <= 0.0031308D ? share * 12.92D : 1.055D * Math.pow(share, 1D / 2.4D) - 0.055D;
        return (int) Math.round(encoded * 255D);
    }
}
