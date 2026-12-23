package art.arcane.iris.probe.cave.view;

import java.awt.image.BufferedImage;

/** The first frame of a block texture. */
record BlockTexture(int size, int[] argb, boolean opaque, boolean translucent) {
    private static final int CUTOUT = 26;

    static BlockTexture of(BufferedImage image) {
        int size = image.getWidth();
        int[] argb = image.getRGB(0, 0, size, Math.min(size, image.getHeight()), null, 0, size);
        if (argb.length < size * size) {
            throw new IllegalArgumentException("Block textures are at least square");
        }
        boolean opaque = true;
        boolean translucent = false;
        for (int pixel : argb) {
            int alpha = pixel >>> 24;
            opaque &= alpha == 255;
            translucent |= alpha >= CUTOUT && alpha < 250;
        }
        return new BlockTexture(size, argb, opaque, translucent);
    }

    static BlockTexture plain(int rgb) {
        return new BlockTexture(1, new int[]{0xFF000000 | rgb}, true, false);
    }

    /** Coordinates run from 0 to 1 with v downwards. */
    int sample(double u, double v) {
        int x = Math.clamp((int) (u * size), 0, size - 1);
        int y = Math.clamp((int) (v * size), 0, size - 1);
        int pixel = argb[y * size + x];
        return pixel >>> 24 < CUTOUT ? 0 : pixel;
    }

    /** The mean colour of the bright pixels, scaled so its strongest channel is 1. */
    float[] glow() {
        double red = 0D;
        double green = 0D;
        double blue = 0D;
        for (int pixel : argb) {
            double r = ((pixel >> 16) & 255) / 255D;
            double g = ((pixel >> 8) & 255) / 255D;
            double b = (pixel & 255) / 255D;
            double weight = Math.pow(Math.max(r, Math.max(g, b)), 3D) * (pixel >>> 24) / 255D;
            red += r * r * weight;
            green += g * g * weight;
            blue += b * b * weight;
        }
        double strongest = Math.max(red, Math.max(green, blue));
        return strongest <= 0D ? new float[]{1F, 1F, 1F}
                : new float[]{(float) (red / strongest), (float) (green / strongest), (float) (blue / strongest)};
    }
}
