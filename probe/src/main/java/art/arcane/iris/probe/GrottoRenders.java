package art.arcane.iris.probe;


import art.arcane.iris.generation.hydrology.underground.Grotto;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Pictures of a captured grotto: a top map, a longitudinal cut, cross-sections and ray-marched views. */
final class GrottoRenders {
    private GrottoRenders() {
    }

    static void render(Grotto grotto, GrottoVolume volume, int sea, File file) throws Exception {
        int[] bounds = grotto.bounds();
        BufferedImage map = topMap(grotto, volume, sea, bounds);
        BufferedImage along = longitudinal(grotto, volume, sea);
        BufferedImage sections = sections(grotto, volume, sea);
        BufferedImage outside = look(grotto, volume, sea, true);
        BufferedImage inside = look(grotto, volume, sea, false);
        int width = Math.max(map.getWidth() + outside.getWidth() + 8, Math.max(along.getWidth(), sections.getWidth()));
        int height = Math.max(map.getHeight(), outside.getHeight() + inside.getHeight() + 8) + along.getHeight() + sections.getHeight() + 24;
        BufferedImage sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sheet.createGraphics();
        graphics.setColor(new Color(24, 24, 28));
        graphics.fillRect(0, 0, width, height);
        graphics.drawImage(map, 0, 0, null);
        graphics.drawImage(outside, map.getWidth() + 8, 0, null);
        graphics.drawImage(inside, map.getWidth() + 8, outside.getHeight() + 8, null);
        int y = Math.max(map.getHeight(), outside.getHeight() + inside.getHeight() + 8) + 8;
        graphics.drawImage(along, 0, y, null);
        graphics.drawImage(sections, 0, y + along.getHeight() + 8, null);
        graphics.dispose();
        ImageIO.write(sheet, "png", file);
    }

    private static BufferedImage topMap(Grotto grotto, GrottoVolume volume, int sea, int[] bounds) {
        int margin = 24;
        int width = bounds[2] - bounds[0] + 1 + 2 * margin;
        int depth = bounds[3] - bounds[1] + 1 + 2 * margin;
        int scale = Math.max(1, Math.min(3, 520 / Math.max(width, depth)));
        BufferedImage image = new BufferedImage(width * scale, depth * scale, BufferedImage.TYPE_INT_RGB);
        for (int pz = 0; pz < depth; pz++) {
            for (int px = 0; px < width; px++) {
                int x = bounds[0] - margin + px;
                int z = bounds[1] - margin + pz;
                int rgb = 0x202024;
                for (int y = volume.bottom + GrottoVolume.LEVELS - 1; y >= volume.bottom; y--) {
                    int cell = volume.at(x, y, z);
                    if (cell == -1) {
                        break;
                    }
                    if ((cell >>> 24) != 0) {
                        double shade = Math.clamp(0.55D + (y - sea) / 80D, 0.4D, 1.15D);
                        rgb = shaded(cell & 0xFFFFFF, shade);
                        break;
                    }
                }
                if (volume.water(x, sea, z) && volume.at(x, sea + 1, z) != -1 && !volume.open(x, sea + 1, z)) {
                    rgb = blend(rgb, 0x4080ff, 0.6D);
                } else if (volume.water(x, sea, z)) {
                    boolean roofed = false;
                    for (int y = sea + 1; y < sea + 70 && !roofed; y++) {
                        roofed = volume.solid(x, y, z);
                    }
                    if (roofed) {
                        rgb = blend(rgb, 0x40e0ff, 0.65D);
                    }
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

    private static int sectionPixel(int cell) {
        if (cell == -1) {
            return 0x303034;
        }
        int kind = cell >>> 24;
        return kind == 0 ? 0xe8f2ff : cell & 0xFFFFFF;
    }

    private static BufferedImage longitudinal(Grotto grotto, GrottoVolume volume, int sea) {
        double total = 0D;
        List<double[]> points = new ArrayList<>();
        int from = Math.max(0, grotto.coast() - 8);
        for (int point = from; point + 1 < grotto.xs().length; point++) {
            double length = Math.hypot(grotto.xs()[point + 1] - grotto.xs()[point], grotto.zs()[point + 1] - grotto.zs()[point]);
            for (double t = 0D; t < length; t += 1D) {
                double share = t / length;
                points.add(new double[]{grotto.xs()[point] + share * (grotto.xs()[point + 1] - grotto.xs()[point]), grotto.zs()[point] + share * (grotto.zs()[point + 1] - grotto.zs()[point])});
            }
            total += length;
        }
        int scale = total > 400D ? 2 : 3;
        int bottom = sea - 16;
        int top = sea + 54;
        BufferedImage image = new BufferedImage(points.size() * scale, (top - bottom) * scale, BufferedImage.TYPE_INT_RGB);
        for (int index = 0; index < points.size(); index++) {
            int x = (int) Math.floor(points.get(index)[0]);
            int z = (int) Math.floor(points.get(index)[1]);
            for (int y = bottom; y < top; y++) {
                int rgb = sectionPixel(volume.at(x, y, z));
                for (int sx = 0; sx < scale; sx++) {
                    for (int sy = 0; sy < scale; sy++) {
                        image.setRGB(index * scale + sx, (top - 1 - y) * scale + sy, rgb);
                    }
                }
            }
        }
        return image;
    }

    private static BufferedImage sections(Grotto grotto, GrottoVolume volume, int sea) {
        int count = 8;
        int half = GrottoProbe.SECTION_HALF;
        int bottom = sea - 14;
        int top = sea + 34;
        int panelWidth = (2 * half + 1) * 4;
        int panelHeight = (top - bottom) * 4;
        int columns = 4;
        BufferedImage image = new BufferedImage(columns * (panelWidth + 4), (count / columns) * (panelHeight + 4), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        int first = grotto.coast();
        int stations = grotto.xs().length - 2 - first;
        for (int panel = 0; panel < count; panel++) {
            int point = first + (int) Math.round((double) panel / (count - 1) * stations);
            double dx = grotto.xs()[point + 1] - grotto.xs()[point];
            double dz = grotto.zs()[point + 1] - grotto.zs()[point];
            double length = Math.max(1e-3D, Math.hypot(dx, dz));
            double nx = -dz / length;
            double nz = dx / length;
            int originX = (panel % columns) * (panelWidth + 4);
            int originY = (panel / columns) * (panelHeight + 4);
            for (int offset = -half; offset <= half; offset++) {
                int x = (int) Math.floor(grotto.xs()[point] + offset * nx);
                int z = (int) Math.floor(grotto.zs()[point] + offset * nz);
                for (int y = bottom; y < top; y++) {
                    graphics.setColor(new Color(sectionPixel(volume.at(x, y, z))));
                    graphics.fillRect(originX + (offset + half) * 4, originY + (top - 1 - y) * 4, 4, 4);
                }
            }
        }
        graphics.dispose();
        return image;
    }

    private static BufferedImage look(Grotto grotto, GrottoVolume volume, int sea, boolean outside) {
        int width = 640;
        int height = 360;
        int coast = grotto.coast();
        double eyeX;
        double eyeZ;
        double aimX;
        double aimZ;
        double eyeY;
        if (outside) {
            int aim = Math.min(grotto.xs().length - 1, coast + 3);
            double dirX = grotto.xs()[aim] - grotto.xs()[0];
            double dirZ = grotto.zs()[aim] - grotto.zs()[0];
            double length = Math.max(1D, Math.hypot(dirX, dirZ));
            eyeX = grotto.xs()[aim] - dirX / length * 30D;
            eyeZ = grotto.zs()[aim] - dirZ / length * 30D;
            aimX = grotto.xs()[aim];
            aimZ = grotto.zs()[aim];
            eyeY = sea + 3.5D;
        } else {
            int at = Math.min(grotto.xs().length - 2, coast + (grotto.xs().length - coast) / 3);
            int aim = Math.min(grotto.xs().length - 1, at + 6);
            double openX = grotto.xs()[at] + 0.5D;
            double openZ = grotto.zs()[at] + 0.5D;
            boolean found = false;
            for (int radius = 0; radius <= 12 && !found; radius++) {
                for (int dz = -radius; dz <= radius && !found; dz++) {
                    for (int dx = -radius; dx <= radius && !found; dx++) {
                        int cx = (int) Math.floor(grotto.xs()[at]) + dx;
                        int cz = (int) Math.floor(grotto.zs()[at]) + dz;
                        if (volume.open(cx, sea + 2, cz) && volume.open(cx + 1, sea + 2, cz) && volume.open(cx - 1, sea + 2, cz) && volume.open(cx, sea + 2, cz + 1) && volume.open(cx, sea + 2, cz - 1)) {
                            openX = cx + 0.5D;
                            openZ = cz + 0.5D;
                            found = true;
                        }
                    }
                }
            }
            eyeX = openX;
            eyeZ = openZ;
            aimX = grotto.xs()[aim] + 0.5D;
            aimZ = grotto.zs()[aim] + 0.5D;
            eyeY = sea + 2.2D;
        }
        double forwardX = aimX - eyeX;
        double forwardZ = aimZ - eyeZ;
        double forwardLength = Math.hypot(forwardX, forwardZ);
        forwardX /= forwardLength;
        forwardZ /= forwardLength;
        double rightX = -forwardZ;
        double rightZ = forwardX;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        double fov = 0.85D;
        for (int py = 0; py < height; py++) {
            for (int px = 0; px < width; px++) {
                double sx = (px - width / 2D) / (width / 2D) * fov;
                double sy = (height / 2D - py) / (width / 2D) * fov + (outside ? 0.1D : 0.05D);
                double rx = forwardX + sx * rightX;
                double rz = forwardZ + sx * rightZ;
                double ry = sy;
                double norm = Math.sqrt(rx * rx + ry * ry + rz * rz);
                image.setRGB(px, py, march(volume, eyeX, eyeY, eyeZ, rx / norm, ry / norm, rz / norm, outside));
            }
        }
        return image;
    }

    private static int march(GrottoVolume volume, double ox, double oy, double oz, double rx, double ry, double rz, boolean outside) {
        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);
        int stepX = rx > 0D ? 1 : -1;
        int stepY = ry > 0D ? 1 : -1;
        int stepZ = rz > 0D ? 1 : -1;
        double tDeltaX = Math.abs(1D / rx);
        double tDeltaY = Math.abs(1D / ry);
        double tDeltaZ = Math.abs(1D / rz);
        double tX = (rx > 0D ? x + 1 - ox : ox - x) * tDeltaX;
        double tY = (ry > 0D ? y + 1 - oy : oy - y) * tDeltaY;
        double tZ = (rz > 0D ? z + 1 - oz : oz - z) * tDeltaZ;
        double t = 0D;
        int axis = 0;
        boolean swam = false;
        int waterTint = 0;
        while (t < 170D) {
            if (tX < tY && tX < tZ) {
                x += stepX;
                t = tX;
                tX += tDeltaX;
                axis = 0;
            } else if (tY < tZ) {
                y += stepY;
                t = tY;
                tY += tDeltaY;
                axis = 1;
            } else {
                z += stepZ;
                t = tZ;
                tZ += tDeltaZ;
                axis = 2;
            }
            int cell = volume.at(x, y, z);
            if (cell == -1) {
                return outside ? 0xa8c8f0 : 0x101014;
            }
            int kind = cell >>> 24;
            if (kind == 2) {
                if (!swam) {
                    swam = true;
                    waterTint = (int) t;
                }
                if (t - waterTint > 7D) {
                    return shaded(GrottoVolume.WATER_COLOR, light(t, axis, outside) * (outside && roofed(volume, x, y, z) ? 0.3D : 0.8D));
                }
                continue;
            }
            if (kind == 0) {
                continue;
            }
            double shade = light(t, axis, outside);
            if (outside && roofed(volume, x, y, z)) {
                shade *= 0.32D;
            }
            int rgb = shaded(cell & 0xFFFFFF, shade);
            if (swam) {
                rgb = blend(rgb, GrottoVolume.WATER_COLOR, 0.55D);
            }
            return rgb;
        }
        return swam ? GrottoVolume.WATER_COLOR : 0xa8c8f0;
    }

    private static boolean roofed(GrottoVolume volume, int x, int y, int z) {
        for (int up = 2; up < 40; up++) {
            if (volume.solid(x, y + up, z)) {
                return true;
            }
        }
        return false;
    }

    private static double light(double t, int axis, boolean outside) {
        double face = axis == 1 ? 1D : axis == 0 ? 0.78D : 0.62D;
        double range = outside ? 1D : Math.clamp(1.15D - t / 70D, 0.22D, 1.1D);
        return face * range;
    }
}
