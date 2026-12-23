package art.arcane.iris.probe.cave.view;

import java.util.List;

/** Follows rays through a scene and shades what they meet, in linear light. One per thread. */
final class CaveTracer {
    private static final float[] LINEAR = new float[256];
    private static final float[] LEVELS = new float[CaveLight.FULL + 1];
    private static final float[] FACE_SHADE = {0.55F, 1F, 0.82F, 0.82F, 0.68F, 0.68F};
    private static final double[][] FACE_NORMALS = {{0D, -1D, 0D}, {0D, 1D, 0D}, {0D, 0D, -1D}, {0D, 0D, 1D}, {-1D, 0D, 0D}, {1D, 0D, 0D}};
    private static final double WATER_TOP = 8D / 9D;
    private static final double SURFACE_NUDGE = 1.0E-3D;
    private static final float[] WATER_TINT = {0.05F, 0.19F, 0.62F};
    private static final float[] WATER_ABSORPTION = {0.32F, 0.11F, 0.05F};
    private static final float[] SKY = {0.30F, 0.52F, 0.95F};
    private static final float[] HAZE = {0.0025F, 0.003F, 0.004F};

    static {
        for (int value = 0; value < 256; value++) {
            double share = value / 255D;
            LINEAR[value] = (float) (share <= 0.04045D ? share / 12.92D : Math.pow((share + 0.055D) / 1.055D, 2.4D));
        }
        for (int level = 0; level <= CaveLight.FULL; level++) {
            double share = level / (double) CaveLight.FULL;
            LEVELS[level] = (float) (share * share * (0.4D + 0.6D * share));
        }
    }

    /** A light with no block of its own. Its shadows are {@code softness} blocks wide at the source. */
    record Lamp(double x, double y, double z, float strength, double range, double softness, float[] colour) {
    }

    /** Ambient and flooded light strengths, the lamps, and how far away the haze has swallowed two thirds of the light. */
    record Lighting(float[] ambient, float blockLight, List<Lamp> lamps, double haze) {
    }

    private final CaveScene scene;
    private final Lighting lighting;
    private final double[] edges = new double[2];
    private final float[] shade = new float[3];
    private final float[] clear = new float[3];
    private final float[] plain = new float[3];
    final float[] colour = new float[3];
    /** Moves every lamp within its softness. Vary it between the rays of a pixel. */
    double swayX;
    double swayY;
    double swayZ;

    CaveTracer(CaveScene scene, Lighting lighting) {
        this.scene = scene;
        this.lighting = lighting;
    }

    private double eyeX;
    private double eyeY;
    private double eyeZ;

    /** Leaves the light arriving along the ray in {@link #colour} and returns how far it went. */
    double trace(double ox, double oy, double oz, double dx, double dy, double dz, double reach) {
        for (int channel = 0; channel < 3; channel++) {
            colour[channel] = 0F;
            clear[channel] = 1F;
        }
        eyeX = ox;
        eyeY = oy;
        eyeZ = oz;
        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);
        int stepX = dx > 0D ? 1 : -1;
        int stepY = dy > 0D ? 1 : -1;
        int stepZ = dz > 0D ? 1 : -1;
        double nextX = dx == 0D ? Double.POSITIVE_INFINITY : ((dx > 0D ? x + 1 : x) - ox) / dx;
        double nextY = dy == 0D ? Double.POSITIVE_INFINITY : ((dy > 0D ? y + 1 : y) - oy) / dy;
        double nextZ = dz == 0D ? Double.POSITIVE_INFINITY : ((dz > 0D ? z + 1 : z) - oz) / dz;
        double strideX = Math.abs(1D / dx);
        double strideY = Math.abs(1D / dy);
        double strideZ = Math.abs(1D / dz);
        double entered = 0D;
        int face = -1;
        int previous = scene.volume.inside(x, y, z) ? scene.cells[scene.volume.index(x, y, z)] : 0;
        boolean submerged = false;
        while (entered < reach) {
            if (!scene.volume.inside(x, y, z)) {
                if (y >= scene.height) {
                    mix(SKY[0], SKY[1], SKY[2], 1F);
                } else {
                    mix(HAZE[0], HAZE[1], HAZE[2], 1F);
                }
                return entered;
            }
            int index = scene.volume.index(x, y, z);
            int id = scene.cells[index];
            double left = Math.min(nextX, Math.min(nextY, nextZ));
            CaveScene.Look look = scene.looks[id];
            if (look.water) {
                submerged = water(ox, oy, oz, dx, dy, dz, x, y, z, entered, left, face, submerged);
            } else {
                submerged = false;
                if (look.lava && lava(ox, oy, oz, dx, dy, dz, x, y, z, entered, left, face)) {
                    return entered;
                }
            }
            if (look.quads) {
                double hit = look.cube ? cube(look, ox, oy, oz, dx, dy, dz, x, y, z, face, id == previous)
                        : quads(look, ox, oy, oz, dx, dy, dz, x, y, z, entered, left);
                if (hit >= 0D) {
                    return hit;
                }
            }
            previous = id;
            entered = left;
            if (nextX <= nextY && nextX <= nextZ) {
                x += stepX;
                nextX += strideX;
                face = stepX > 0 ? 4 : 5;
            } else if (nextY <= nextZ) {
                y += stepY;
                nextY += strideY;
                face = stepY > 0 ? 0 : 1;
            } else {
                z += stepZ;
                nextZ += strideZ;
                face = stepZ > 0 ? 2 : 3;
            }
        }
        return entered;
    }

    /** The colour of a rock face where a drawing cuts through it, without light. */
    void cut(int x, int y, int z, int face, double[] point) {
        CaveScene.Look look = scene.looks[scene.cells[scene.volume.index(x, y, z)]];
        double[] normal = FACE_NORMALS[face];
        colour[0] = 0F;
        colour[1] = 0F;
        colour[2] = 0F;
        BlockQuad[] quads = look.cube ? shape(look, x, y, z).faces[face] : new BlockQuad[0];
        for (int index = quads.length - 1; index >= 0; index--) {
            BlockQuad quad = quads[index];
            if (quad.hit(point[0] - x + normal[0], point[1] - y + normal[1], point[2] - z + normal[2], -normal[0], -normal[1], -normal[2], edges) < 0D) {
                continue;
            }
            int pixel = quad.pixel(edges[0], edges[1]);
            if (pixel != 0) {
                albedo(pixel, quad.tint());
                System.arraycopy(shade, 0, colour, 0, 3);
                return;
            }
        }
    }

    private BlockShape shape(CaveScene.Look look, int x, int y, int z) {
        return look.shape(x + scene.volume.originX(), y + scene.volume.minY(), z + scene.volume.originZ());
    }

    private double cube(CaveScene.Look look, double ox, double oy, double oz, double dx, double dy, double dz, int x, int y, int z, int face,
                        boolean continued) {
        if (face < 0 || continued && !look.opaque) {
            return -1D;
        }
        BlockQuad[] quads = shape(look, x, y, z).faces[face];
        for (int index = quads.length - 1; index >= 0; index--) {
            BlockQuad quad = quads[index];
            double distance = quad.hit(ox - x, oy - y, oz - z, dx, dy, dz, edges);
            if (distance < 0D) {
                continue;
            }
            int pixel = quad.pixel(edges[0], edges[1]);
            if (pixel != 0 && surface(look, quad, pixel, ox + dx * distance, oy + dy * distance, oz + dz * distance)) {
                return distance;
            }
        }
        return -1D;
    }

    private double quads(CaveScene.Look look, double ox, double oy, double oz, double dx, double dy, double dz, int x, int y, int z,
                         double entered, double left) {
        BlockQuad[] quads = shape(look, x, y, z).quads;
        double from = entered - 1.0E-6D;
        while (true) {
            double nearest = left + 1.0E-6D;
            BlockQuad seen = null;
            int colour = 0;
            for (BlockQuad quad : quads) {
                double distance = quad.hit(ox - x, oy - y, oz - z, dx, dy, dz, edges);
                if (distance <= from || distance > nearest) {
                    continue;
                }
                int pixel = quad.pixel(edges[0], edges[1]);
                if (pixel != 0) {
                    nearest = distance;
                    seen = quad;
                    colour = pixel;
                }
            }
            if (seen == null) {
                return -1D;
            }
            if (surface(look, seen, colour, ox + dx * nearest, oy + dy * nearest, oz + dz * nearest)) {
                return nearest;
            }
            from = nearest + 1.0E-6D;
        }
    }

    /** Shades a hit and lays it over what is behind. Returns whether nothing behind it can be seen. */
    private boolean surface(CaveScene.Look look, BlockQuad quad, int pixel, double px, double py, double pz) {
        albedo(pixel, quad.tint());
        double[] normal = quad.normal();
        illuminate(px, py, pz, normal[0], normal[1], normal[2], look.block.light(), look.cube || quad.coveredFace() >= 0);
        haze(px, py, pz);
        int alpha = pixel >>> 24;
        boolean solid = !quad.texture().translucent() || alpha >= 250;
        mix(shade[0], shade[1], shade[2], solid ? 1F : alpha / 255F);
        return solid;
    }

    private void albedo(int pixel, int tint) {
        shade[0] = LINEAR[(pixel >> 16) & 255];
        shade[1] = LINEAR[(pixel >> 8) & 255];
        shade[2] = LINEAR[pixel & 255];
        if (tint >= 0) {
            shade[0] *= LINEAR[(tint >> 16) & 255];
            shade[1] *= LINEAR[(tint >> 8) & 255];
            shade[2] *= LINEAR[tint & 255];
        }
    }

    private void haze(double px, double py, double pz) {
        if (lighting.haze() <= 0D) {
            return;
        }
        double share = Math.sqrt((px - eyeX) * (px - eyeX) + (py - eyeY) * (py - eyeY) + (pz - eyeZ) * (pz - eyeZ)) / lighting.haze();
        float kept = (float) Math.exp(-share * share);
        for (int channel = 0; channel < 3; channel++) {
            shade[channel] = shade[channel] * kept + HAZE[channel] * (1F - kept);
        }
    }

    private void mix(float red, float green, float blue, float share) {
        colour[0] += clear[0] * share * red;
        colour[1] += clear[1] * share * green;
        colour[2] += clear[2] * share * blue;
        clear[0] *= 1F - share;
        clear[1] *= 1F - share;
        clear[2] *= 1F - share;
    }

    /** Turns the albedo in {@link #shade} into the light leaving the point. */
    private void illuminate(double px, double py, double pz, double nx, double ny, double nz, int emitted, boolean wall) {
        double offset = wall ? 0.5D : 0.05D;
        double sx = px + nx * offset - 0.5D;
        double sy = py + ny * offset - 0.5D;
        double sz = pz + nz * offset - 0.5D;
        int baseX = (int) Math.floor(sx);
        int baseY = (int) Math.floor(sy);
        int baseZ = (int) Math.floor(sz);
        float red = 0F;
        float green = 0F;
        float blue = 0F;
        float open = 0F;
        for (int corner = 0; corner < 8; corner++) {
            int x = baseX + (corner & 1);
            int y = baseY + (corner >> 1 & 1);
            int z = baseZ + (corner >> 2);
            float weight = (float) (((corner & 1) == 0 ? 1D - (sx - baseX) : sx - baseX) * ((corner >> 1 & 1) == 0 ? 1D - (sy - baseY) : sy - baseY)
                    * (corner >> 2 == 0 ? 1D - (sz - baseZ) : sz - baseZ));
            if (weight <= 0F || !scene.volume.inside(x, y, z)) {
                continue;
            }
            int index = scene.volume.index(x, y, z);
            if (scene.opaque(index)) {
                continue;
            }
            open += weight;
            int level = scene.light.level(index);
            if (level > 0) {
                float[] tone = scene.light.colour(index);
                float strength = weight * LEVELS[level];
                red += strength * tone[0];
                green += strength * tone[1];
                blue += strength * tone[2];
            }
        }
        float corners = wall ? 0.22F + 0.78F * open : 1F;
        float flooded = open <= 0F ? 0F : lighting.blockLight() / open * corners;
        float facing = (float) (Math.abs(ny) * (ny > 0D ? FACE_SHADE[1] : FACE_SHADE[0]) + Math.abs(nz) * FACE_SHADE[2] + Math.abs(nx) * FACE_SHADE[4])
                / (float) (Math.abs(nx) + Math.abs(ny) + Math.abs(nz));
        float crowded = Math.clamp(1.3F - 1.25F * crowd(px + nx * 1.5D, py + ny * 1.5D, pz + nz * 1.5D), 0.25F, 1F);
        System.arraycopy(lighting.ambient(), 0, plain, 0, 3);
        for (Lamp lamp : lighting.lamps()) {
            float strength = lamp(lamp, px, py, pz, nx, ny, nz, wall);
            plain[0] += strength * lamp.colour()[0];
            plain[1] += strength * lamp.colour()[1];
            plain[2] += strength * lamp.colour()[2];
        }
        float dulled = facing * corners * crowded;
        float own = emitted == 0 ? 0F : 0.9F * emitted / CaveLight.FULL;
        shade[0] *= dulled * plain[0] + flooded * red + own;
        shade[1] *= dulled * plain[1] + flooded * green + own;
        shade[2] *= dulled * plain[2] + flooded * blue + own;
    }

    private float crowd(double px, double py, double pz) {
        double sx = px - 0.5D;
        double sy = py - 0.5D;
        double sz = pz - 0.5D;
        int baseX = (int) Math.floor(sx);
        int baseY = (int) Math.floor(sy);
        int baseZ = (int) Math.floor(sz);
        double sum = 0D;
        for (int corner = 0; corner < 8; corner++) {
            int x = Math.clamp(baseX + (corner & 1), 0, scene.width - 1);
            int y = Math.clamp(baseY + (corner >> 1 & 1), 0, scene.height - 1);
            int z = Math.clamp(baseZ + (corner >> 2), 0, scene.width - 1);
            sum += ((corner & 1) == 0 ? 1D - (sx - baseX) : sx - baseX) * ((corner >> 1 & 1) == 0 ? 1D - (sy - baseY) : sy - baseY)
                    * (corner >> 2 == 0 ? 1D - (sz - baseZ) : sz - baseZ) * (scene.crowd[scene.volume.index(x, y, z)] & 255);
        }
        return (float) (sum / 255D);
    }

    private float lamp(Lamp lamp, double px, double py, double pz, double nx, double ny, double nz, boolean wall) {
        double toX = lamp.x() + swayX * lamp.softness() - px;
        double toY = lamp.y() + swayY * lamp.softness() - py;
        double toZ = lamp.z() + swayZ * lamp.softness() - pz;
        double distance = Math.sqrt(toX * toX + toY * toY + toZ * toZ);
        double facing = (toX * nx + toY * ny + toZ * nz) / Math.max(distance, 1.0E-6D);
        double lit = wall ? 0.12D + 0.88D * Math.max(0D, facing) : 0.7D;
        double share = distance / lamp.range();
        double strength = lamp.strength() * lit / (1D + share * share);
        boolean shadowed = blocked(px + nx * SURFACE_NUDGE, py + ny * SURFACE_NUDGE, pz + nz * SURFACE_NUDGE, toX, toY, toZ);
        return (float) (shadowed ? strength * 0.15D : strength);
    }

    /** Whether an opaque block stands between a point and the point {@code (dx, dy, dz)} away from it. */
    private boolean blocked(double ox, double oy, double oz, double dx, double dy, double dz) {
        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);
        int stepX = dx > 0D ? 1 : -1;
        int stepY = dy > 0D ? 1 : -1;
        int stepZ = dz > 0D ? 1 : -1;
        double nextX = dx == 0D ? Double.POSITIVE_INFINITY : ((dx > 0D ? x + 1 : x) - ox) / dx;
        double nextY = dy == 0D ? Double.POSITIVE_INFINITY : ((dy > 0D ? y + 1 : y) - oy) / dy;
        double nextZ = dz == 0D ? Double.POSITIVE_INFINITY : ((dz > 0D ? z + 1 : z) - oz) / dz;
        double strideX = Math.abs(1D / dx);
        double strideY = Math.abs(1D / dy);
        double strideZ = Math.abs(1D / dz);
        while (scene.volume.inside(x, y, z)) {
            if (scene.opaque(scene.volume.index(x, y, z))) {
                return true;
            }
            if (Math.min(nextX, Math.min(nextY, nextZ)) >= 1D) {
                return false;
            }
            if (nextX <= nextY && nextX <= nextZ) {
                x += stepX;
                nextX += strideX;
            } else if (nextY <= nextZ) {
                y += stepY;
                nextY += strideY;
            } else {
                z += stepZ;
                nextZ += strideZ;
            }
        }
        return false;
    }

    private boolean fluidAbove(int x, int y, int z, boolean water) {
        if (y + 1 >= scene.height) {
            return false;
        }
        CaveScene.Look above = scene.looks[scene.cells[scene.volume.index(x, y + 1, z)]];
        return water ? above.water : above.lava;
    }

    /** Distance at which the ray is inside the fluid of a cell, or -1 when it passes above the surface. */
    private double enter(double oy, double dy, int y, double entered, double left, boolean full) {
        double top = y + WATER_TOP;
        if (full || oy + dy * entered <= top) {
            return entered;
        }
        double crossing = dy < 0D ? (top - oy) / dy : Double.POSITIVE_INFINITY;
        return crossing < left ? crossing : -1D;
    }

    private boolean water(double ox, double oy, double oz, double dx, double dy, double dz, int x, int y, int z, double entered, double left,
                          int face, boolean submerged) {
        boolean full = fluidAbove(x, y, z, true);
        double start = enter(oy, dy, y, entered, left, full);
        if (start < 0D) {
            return false;
        }
        double px = ox + dx * start;
        double py = oy + dy * start;
        double pz = oz + dz * start;
        if (!submerged && face >= 0) {
            double[] normal = start > entered ? FACE_NORMALS[1] : FACE_NORMALS[face];
            int pixel = scene.waterTexture.sample(normal[0] != 0D ? pz - z : px - x, normal[1] != 0D ? pz - z : y + 1 - py);
            float ripple = LINEAR[(pixel >> 8) & 255];
            shade[0] = WATER_TINT[0] * (0.6F + ripple);
            shade[1] = WATER_TINT[1] * (0.6F + ripple);
            shade[2] = WATER_TINT[2] * (0.6F + ripple);
            illuminate(px, py, pz, normal[0], normal[1], normal[2], 0, true);
            haze(px, py, pz);
            mix(shade[0], shade[1], shade[2], 0.38F);
        }
        double end = left;
        if (!full && dy > 0D) {
            end = Math.min(end, (y + WATER_TOP - oy) / dy);
        }
        float length = (float) Math.max(0D, end - start);
        for (int channel = 0; channel < 3; channel++) {
            clear[channel] *= (float) Math.exp(-WATER_ABSORPTION[channel] * length);
        }
        return end >= left;
    }

    private boolean lava(double ox, double oy, double oz, double dx, double dy, double dz, int x, int y, int z, double entered, double left, int face) {
        double start = enter(oy, dy, y, entered, left, fluidAbove(x, y, z, false));
        if (start < 0D) {
            return false;
        }
        double px = ox + dx * start - x;
        double py = oy + dy * start - y;
        double pz = oz + dz * start - z;
        boolean top = start > entered || face <= 1;
        int pixel = scene.lavaTexture.sample(!top && face >= 4 ? pz : px, top ? pz : 1D - py);
        mix(1.6F * LINEAR[(pixel >> 16) & 255], 1.6F * LINEAR[(pixel >> 8) & 255], 1.6F * LINEAR[pixel & 255], 1F);
        return true;
    }
}
