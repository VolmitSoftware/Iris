package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveShape;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Draws a generated water cave from above, along its length, across it and from inside. */
final class WaterCaveViews {
    private static final int HALF = 28;
    private static final int GAP = 8;
    private static final int LOOK_WIDTH = 640;
    private static final int LOOK_HEIGHT = 360;
    private static final int SKY = 0xa8c8f0;
    private static final int AIR = 0xe8f2ff;

    private final BlockVolume volume;
    private final WaterCave cave;
    private final float[] xs;
    private final float[] zs;

    WaterCaveViews(BlockVolume volume, WaterCave cave) {
        this.volume = volume;
        this.cave = cave;
        this.xs = cave.main().xs();
        this.zs = cave.main().zs();
    }

    void draw(File file) throws IOException {
        BufferedImage map = map();
        BufferedImage along = along();
        BufferedImage across = across();
        List<BufferedImage> looks = looks();
        int looksWidth = 2 * LOOK_WIDTH + GAP;
        int looksHeight = (looks.size() + 1) / 2 * (LOOK_HEIGHT + GAP);
        int width = Math.max(map.getWidth() + GAP + looksWidth, Math.max(along.getWidth(), across.getWidth()));
        int upper = Math.max(map.getHeight(), looksHeight) + GAP;
        BufferedImage sheet = new BufferedImage(width, upper + along.getHeight() + GAP + across.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sheet.createGraphics();
        graphics.setColor(new Color(24, 24, 28));
        graphics.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        graphics.drawImage(map, 0, 0, null);
        for (int index = 0; index < looks.size(); index++) {
            graphics.drawImage(looks.get(index), map.getWidth() + GAP + index % 2 * (LOOK_WIDTH + GAP), index / 2 * (LOOK_HEIGHT + GAP), null);
        }
        graphics.drawImage(along, 0, upper, null);
        graphics.drawImage(across, 0, upper + along.getHeight() + GAP, null);
        graphics.dispose();
        ImageIO.write(sheet, "png", file);
    }

    /** Ground from above with the cave drawn over it. */
    private BufferedImage map() {
        int[] bounds = cave.bounds();
        int margin = 24;
        int width = bounds[2] - bounds[0] + 1 + 2 * margin;
        int depth = bounds[3] - bounds[1] + 1 + 2 * margin;
        int scale = Math.max(1, Math.min(3, 720 / Math.max(width, depth)));
        WaterCaveShape shape = new WaterCaveShape(cave);
        int level = cave.level();
        BufferedImage image = new BufferedImage(width * scale, depth * scale, BufferedImage.TYPE_INT_RGB);
        for (int pz = 0; pz < depth; pz++) {
            for (int px = 0; px < width; px++) {
                int x = bounds[0] - margin + px;
                int z = bounds[1] - margin + pz;
                int rgb = ground(x, z, level);
                if (shape.near(x, z) && shape.inside(x, level, z)) {
                    rgb = blend(rgb, 0x50e8ff, 0.75D);
                } else if (tunnel(shape, x, z)) {
                    rgb = blend(rgb, 0xffb040, 0.7D);
                }
                for (int sz = 0; sz < scale; sz++) {
                    for (int sx = 0; sx < scale; sx++) {
                        image.setRGB(px * scale + sx, pz * scale + sz, rgb);
                    }
                }
            }
        }
        return image;
    }

    private boolean tunnel(WaterCaveShape shape, int x, int z) {
        if (cave.tunnel() == null) {
            return false;
        }
        for (int y = shape.minY(); y <= shape.maxY(); y++) {
            if (shape.inTunnel(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    private int ground(int x, int z, int level) {
        if (!volume.known(x, z)) {
            return 0x202024;
        }
        for (int y = volume.height() - 1; y >= 0; y--) {
            int cell = volume.at(x, y, z);
            if (cell >>> 24 != BlockVolume.OPEN) {
                return shaded(cell & 0xFFFFFF, Math.clamp(0.55D + (y - level) / 90D, 0.4D, 1.15D));
            }
        }
        return 0x202024;
    }

    /** The cut along the main passage and the dry way on. */
    private BufferedImage along() {
        List<int[]> line = new ArrayList<>();
        trace(xs, zs, Math.max(0, cave.main().mouth() - 8), xs.length - 1, line);
        if (cave.tunnel() != null) {
            trace(cave.tunnel().xs(), cave.tunnel().zs(), 0, cave.tunnel().xs().length - 1, line);
        }
        WaterCaveShape shape = new WaterCaveShape(cave);
        int bottom = Math.max(0, shape.minY() - 10);
        int top = Math.min(volume.height(), Math.max(shape.maxY(), cave.level()) + 40);
        int scale = line.size() > 500 ? 2 : 3;
        BufferedImage image = new BufferedImage(line.size() * scale, (top - bottom) * scale, BufferedImage.TYPE_INT_RGB);
        for (int index = 0; index < line.size(); index++) {
            for (int y = bottom; y < top; y++) {
                fill(image, index * scale, (top - 1 - y) * scale, scale, pixel(volume.at(line.get(index)[0], y, line.get(index)[1])));
            }
        }
        return image;
    }

    private static void trace(float[] xs, float[] zs, int from, int to, List<int[]> line) {
        for (int point = from; point < to; point++) {
            double length = Math.hypot(xs[point + 1] - xs[point], zs[point + 1] - zs[point]);
            for (double t = 0D; t < length; t += 1D) {
                double share = t / length;
                line.add(new int[]{(int) Math.floor(xs[point] + share * (xs[point + 1] - xs[point])), (int) Math.floor(zs[point] + share * (zs[point + 1] - zs[point]))});
            }
        }
    }

    private BufferedImage across() {
        int panels = 10;
        int columns = 5;
        int below = 12;
        int above = 34;
        int scale = 4;
        int panelWidth = (2 * HALF + 1) * scale;
        int panelHeight = (below + above) * scale;
        BufferedImage image = new BufferedImage(columns * (panelWidth + 4), panels / columns * (panelHeight + 4), BufferedImage.TYPE_INT_RGB);
        int first = cave.main().mouth();
        for (int panel = 0; panel < panels; panel++) {
            int point = Math.min(xs.length - 2, first + (int) Math.round((double) panel / (panels - 1) * (xs.length - 2 - first)));
            double dx = xs[point + 1] - xs[point];
            double dz = zs[point + 1] - zs[point];
            double length = Math.max(1e-3D, Math.hypot(dx, dz));
            for (int offset = -HALF; offset <= HALF; offset++) {
                int x = (int) Math.floor(xs[point] - offset * dz / length);
                int z = (int) Math.floor(zs[point] + offset * dx / length);
                for (int y = -below; y < above; y++) {
                    fill(image, panel % columns * (panelWidth + 4) + (offset + HALF) * scale, panel / columns * (panelHeight + 4) + (above - 1 - y) * scale, scale,
                            pixel(volume.at(x, cave.level() + y, z)));
                }
            }
        }
        return image;
    }

    private List<BufferedImage> looks() {
        List<BufferedImage> looks = new ArrayList<>();
        int mouth = cave.main().mouth();
        int last = xs.length - 1;
        int aim = Math.min(last, mouth + 3);
        double backX = xs[aim] - xs[0];
        double backZ = zs[aim] - zs[0];
        double length = Math.max(1D, Math.hypot(backX, backZ));
        looks.add(look(xs[aim] - backX / length * 26D, cave.level() + 5D, zs[aim] - backZ / length * 26D, xs[aim], zs[aim], true));
        looks.add(inside(mouth + (last - mouth) / 3, 5));
        looks.add(inside(mouth + 2 * (last - mouth) / 3, 5));
        looks.add(inside(last - 1, -6));
        return looks;
    }

    private BufferedImage inside(int at, int ahead) {
        int aim = Math.clamp(at + ahead, 0, xs.length - 1);
        double floor = cave.main().centre()[at] - cave.main().floor()[at];
        int eye = (int) Math.max(cave.level() + 2, Math.ceil(floor) + 2);
        for (int radius = 0; radius <= 12; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    int x = (int) Math.floor(xs[at]) + dx;
                    int z = (int) Math.floor(zs[at]) + dz;
                    if (volume.open(x, eye, z) && volume.open(x + 1, eye, z) && volume.open(x - 1, eye, z) && volume.open(x, eye, z + 1) && volume.open(x, eye, z - 1)) {
                        return look(x + 0.5D, eye + 0.4D, z + 0.5D, xs[aim], zs[aim], false);
                    }
                }
            }
        }
        return look(xs[at], eye + 0.4D, zs[at], xs[aim], zs[aim], false);
    }

    private BufferedImage look(double eyeX, double eyeY, double eyeZ, double aimX, double aimZ, boolean outside) {
        double forwardX = aimX - eyeX;
        double forwardZ = aimZ - eyeZ;
        double length = Math.max(1e-3D, Math.hypot(forwardX, forwardZ));
        forwardX /= length;
        forwardZ /= length;
        double fov = 0.9D;
        BufferedImage image = new BufferedImage(LOOK_WIDTH, LOOK_HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int py = 0; py < LOOK_HEIGHT; py++) {
            for (int px = 0; px < LOOK_WIDTH; px++) {
                double sx = (px - LOOK_WIDTH / 2D) / (LOOK_WIDTH / 2D) * fov;
                double ry = (LOOK_HEIGHT / 2D - py) / (LOOK_WIDTH / 2D) * fov + 0.05D;
                double rx = forwardX - sx * forwardZ;
                double rz = forwardZ + sx * forwardX;
                double norm = Math.sqrt(rx * rx + ry * ry + rz * rz);
                image.setRGB(px, py, march(eyeX, eyeY, eyeZ, rx / norm, ry / norm, rz / norm, outside));
            }
        }
        return image;
    }

    private int march(double ox, double oy, double oz, double rx, double ry, double rz, boolean outside) {
        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);
        double tDeltaX = Math.abs(1D / rx);
        double tDeltaY = Math.abs(1D / ry);
        double tDeltaZ = Math.abs(1D / rz);
        double tX = (rx > 0D ? x + 1 - ox : ox - x) * tDeltaX;
        double tY = (ry > 0D ? y + 1 - oy : oy - y) * tDeltaY;
        double tZ = (rz > 0D ? z + 1 - oz : oz - z) * tDeltaZ;
        double t = 0D;
        double entered = -1D;
        boolean spray = false;
        while (t < 190D) {
            int axis;
            if (tX < tY && tX < tZ) {
                x += rx > 0D ? 1 : -1;
                t = tX;
                tX += tDeltaX;
                axis = 0;
            } else if (tY < tZ) {
                y += ry > 0D ? 1 : -1;
                t = tY;
                tY += tDeltaY;
                axis = 1;
            } else {
                z += rz > 0D ? 1 : -1;
                t = tZ;
                tZ += tDeltaZ;
                axis = 2;
            }
            int cell = volume.at(x, y, z);
            if (cell == BlockVolume.UNKNOWN) {
                return outside ? SKY : 0x101014;
            }
            int kind = cell >>> 24;
            if (kind == BlockVolume.OPEN) {
                continue;
            }
            if (kind == BlockVolume.FALLING) {
                spray = true;
                continue;
            }
            double shade = light(t, axis, outside) * (outside && roofed(x, y, z) ? 0.35D : 1D);
            if (kind == BlockVolume.WATER) {
                entered = entered < 0D ? t : entered;
                if (t - entered <= 7D) {
                    continue;
                }
                return tint(shaded(BlockVolume.WATER_COLOR, 0.85D * shade), spray, shade);
            }
            int rgb = shaded(cell & 0xFFFFFF, shade);
            return tint(entered >= 0D ? blend(rgb, shaded(BlockVolume.WATER_COLOR, shade), 0.55D) : rgb, spray, shade);
        }
        return entered >= 0D ? BlockVolume.WATER_COLOR : SKY;
    }

    private static int tint(int rgb, boolean spray, double shade) {
        return spray ? blend(rgb, shaded(0x9cc4ff, Math.min(1D, shade + 0.25D)), 0.6D) : rgb;
    }

    private boolean roofed(int x, int y, int z) {
        for (int up = 2; up < 40; up++) {
            if (volume.solid(x, y + up, z)) {
                return true;
            }
        }
        return false;
    }

    private static double light(double t, int axis, boolean outside) {
        double face = axis == 1 ? 1D : axis == 0 ? 0.78D : 0.62D;
        return face * (outside ? 1D : Math.clamp(1.15D - t / 70D, 0.22D, 1.1D));
    }

    private static int pixel(int cell) {
        return cell == BlockVolume.UNKNOWN ? 0x303034 : cell >>> 24 == BlockVolume.OPEN ? AIR : cell & 0xFFFFFF;
    }

    private static void fill(BufferedImage image, int x, int y, int scale, int rgb) {
        for (int sy = 0; sy < scale; sy++) {
            for (int sx = 0; sx < scale; sx++) {
                image.setRGB(x + sx, y + sy, rgb);
            }
        }
    }

    private static int shaded(int rgb, double shade) {
        int r = (int) Math.clamp(((rgb >> 16) & 255) * shade, 0D, 255D);
        int g = (int) Math.clamp(((rgb >> 8) & 255) * shade, 0D, 255D);
        int b = (int) Math.clamp((rgb & 255) * shade, 0D, 255D);
        return r << 16 | g << 8 | b;
    }

    private static int blend(int a, int b, double t) {
        int r = (int) (((a >> 16) & 255) * (1D - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1D - t) + ((b >> 8) & 255) * t);
        int blue = (int) ((a & 255) * (1D - t) + (b & 255) * t);
        return r << 16 | g << 8 | blue;
    }
}
