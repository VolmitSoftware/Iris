/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.studio.map;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.studio.map.BlockModel.Face;
import art.arcane.iris.studio.map.BlockModel.TextureMapping;
import art.arcane.iris.studio.map.BlockTextures.BlockTexture;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Draws blocks the way someone standing among them sees them: in perspective, and lit by the blocks that shine. */
final class InsideView {
    private static final double SIGHT = Math.tan(Math.toRadians(39));
    private static final double NEAREST = 0.05D;
    private static final double EDGE = 1e-6D;
    private static final int BRIGHTEST = 15;
    private static final double DARK = 0.46D;
    private static final double FULL_ALPHA = 255D;
    private static final int[][] AROUND = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private final Vec3 eye;
    private final Vec3 ahead;
    private final Vec3 right;
    private final Vec3 up;
    private final int width;
    private final int height;
    private final double focal;
    private final int[] pixels;
    private final double[] nearest;
    private final Map<IrisBlockVector, Integer> light;

    private InsideView(BufferedImage image, Vec3 eye, double yaw, double pitch, Map<IrisBlockVector, Integer> light) {
        this.eye = eye;
        this.width = image.getWidth();
        this.height = image.getHeight();
        this.focal = height / 2D / SIGHT;
        this.ahead = new Vec3(Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        this.right = new Vec3(-Math.cos(yaw), 0, Math.sin(yaw));
        this.up = new Vec3(Math.sin(yaw) * Math.sin(pitch), Math.cos(pitch), Math.cos(yaw) * Math.sin(pitch));
        this.pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        this.nearest = new double[pixels.length];
        this.light = light;
        Arrays.fill(nearest, Double.POSITIVE_INFINITY);
    }

    /**
     * @param yaw   radians the view is turned from south toward east
     * @param pitch radians the view looks down
     */
    static BufferedImage draw(ObjectMesh mesh, Map<IrisBlockVector, NativeBlockState> blocks, Vec3 eye, double yaw, double pitch, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        InsideView view = new InsideView(image, eye, yaw, pitch, light(blocks));
        mesh.solidQuads().forEach(quad -> view.drawQuad(quad, false));
        List<ObjectMesh.Quad> blended = new ArrayList<>(mesh.translucentQuads());
        blended.sort(Comparator.comparingDouble(quad -> -view.distance(quad)));
        blended.forEach(quad -> view.drawQuad(quad, true));
        return image;
    }

    /** How bright each open block is, spreading from what shines and losing one step per block. */
    private static Map<IrisBlockVector, Integer> light(Map<IrisBlockVector, NativeBlockState> blocks) {
        Map<IrisBlockVector, Integer> light = new HashMap<>();
        List<ArrayDeque<IrisBlockVector>> byLevel = new ArrayList<>();
        for (int level = 0; level <= BRIGHTEST; level++) {
            byLevel.add(new ArrayDeque<>());
        }
        blocks.forEach((at, state) -> {
            int shines = shining(state);
            if (shines > 0) {
                light.put(at, shines);
                byLevel.get(shines).add(at);
            }
        });
        for (int level = BRIGHTEST; level > 1; level--) {
            for (IrisBlockVector at : byLevel.get(level)) {
                if (light.get(at) != level) {
                    continue;
                }
                for (int[] step : AROUND) {
                    IrisBlockVector next = new IrisBlockVector(at.getBlockX() + step[0], at.getBlockY() + step[1], at.getBlockZ() + step[2]);
                    NativeBlockState state = blocks.get(next);
                    if ((state == null || !state.isOccluding()) && light.getOrDefault(next, 0) < level - 1) {
                        light.put(next, level - 1);
                        byLevel.get(level - 1).add(next);
                    }
                }
            }
        }
        return light;
    }

    private static int shining(NativeBlockState state) {
        String key = state.key();
        String name = key.substring(key.indexOf(':') + 1).replaceAll("\\[.*", "");
        if (key.contains("lit=false")) {
            return 0;
        }
        return switch (name) {
            case "lava", "glowstone", "sea_lantern", "shroomlight", "jack_o_lantern", "lantern", "campfire", "beacon", "ochre_froglight", "pearlescent_froglight",
                 "verdant_froglight", "redstone_lamp", "fire", "end_rod", "conduit", "copper_bulb", "waxed_copper_bulb", "lava_cauldron" -> 15;
            case "torch", "wall_torch", "cave_vines", "cave_vines_plant" -> 14;
            case "furnace", "blast_furnace", "smoker" -> 13;
            case "soul_lantern", "soul_torch", "soul_wall_torch", "soul_campfire", "crying_obsidian", "soul_fire" -> 10;
            case "enchanting_table", "ender_chest", "glow_lichen", "redstone_torch" -> 7;
            case "sea_pickle", "sculk_catalyst" -> 6;
            case "amethyst_cluster" -> 5;
            case "magma_block" -> 3;
            default -> name.endsWith("candle") ? 9 : name.endsWith("copper_lantern") ? 15 : name.endsWith("copper_torch") || name.endsWith("copper_wall_torch") ? 14 : 0;
        };
    }

    private double brightness(ObjectMesh.Quad quad) {
        Face face = quad.face();
        int own = light.getOrDefault(new IrisBlockVector(quad.x(), quad.y(), quad.z()), 0);
        int before = light.getOrDefault(new IrisBlockVector(quad.x() + (int) Math.round(face.normal().x()), quad.y() + (int) Math.round(face.normal().y()),
                quad.z() + (int) Math.round(face.normal().z())), 0);
        return DARK + (1 - DARK) * Math.pow(Math.max(own, before) / (double) BRIGHTEST, 1.3);
    }

    private double distance(ObjectMesh.Quad quad) {
        Face face = quad.face();
        Vec3 middle = new Vec3(quad.originX(), quad.originY(), quad.originZ()).plus(face.edgeU().times(0.5)).plus(face.edgeV().times(0.5)).minus(eye);
        return dot(middle, middle);
    }

    private static double dot(Vec3 one, Vec3 other) {
        return one.x() * other.x() + one.y() * other.y() + one.z() * other.z();
    }

    private static Vec3 cross(Vec3 one, Vec3 other) {
        return new Vec3(one.y() * other.z() - one.z() * other.y(), one.z() * other.x() - one.x() * other.z(), one.x() * other.y() - one.y() * other.x());
    }

    private void drawQuad(ObjectMesh.Quad quad, boolean blended) {
        Face face = quad.face();
        Vec3 origin = new Vec3(quad.originX(), quad.originY(), quad.originZ()).minus(eye);
        Vec3 plane = cross(face.edgeU(), face.edgeV());
        double offset = dot(plane, origin);
        if (dot(face.normal(), origin) >= 0 || dot(plane, plane) < EDGE) {
            return;
        }
        int[] frame = frame(List.of(origin, origin.plus(face.edgeU()), origin.plus(face.edgeU()).plus(face.edgeV()), origin.plus(face.edgeV())));
        if (frame == null) {
            return;
        }
        Vec3 alongU = cross(face.edgeV(), plane).times(1 / dot(plane, plane));
        Vec3 alongV = cross(plane, face.edgeU()).times(1 / dot(plane, plane));
        double shade = face.shade() * brightness(quad);
        for (int y = frame[1]; y <= frame[3]; y++) {
            for (int x = frame[0]; x <= frame[2]; x++) {
                Vec3 ray = ahead.times(focal).plus(right.times(x + 0.5 - width / 2D)).plus(up.times(height / 2D - y - 0.5));
                double reach = offset / dot(plane, ray);
                double depth = reach * focal;
                if (!(depth > NEAREST) || depth >= nearest[y * width + x]) {
                    continue;
                }
                Vec3 inside = ray.times(reach).minus(origin);
                double u = dot(inside, alongU);
                double v = dot(inside, alongV);
                if (u >= -EDGE && u <= 1 + EDGE && v >= -EDGE && v <= 1 + EDGE) {
                    paint(face, y * width + x, u, v, shade, depth, blended ? quad.opacity() : -1);
                }
            }
        }
    }

    private void paint(Face face, int index, double u, double v, double shade, double depth, double opacity) {
        BlockTexture texture = face.texture();
        TextureMapping mapping = face.mapping();
        int texelX = Math.clamp((int) ((mapping.u() + u * mapping.uAlongU() + v * mapping.uAlongV()) * texture.width()), 0, texture.width() - 1);
        int texelY = Math.clamp((int) ((mapping.v() + u * mapping.vAlongU() + v * mapping.vAlongV()) * texture.height()), 0, texture.height() - 1);
        int texel = texelY * texture.width() + texelX;
        if (!texture.opaque()[texel]) {
            return;
        }
        int color = BlockPreviewColors.shade(texture.pixels()[texel], shade);
        if (opacity < 0) {
            nearest[index] = depth;
            pixels[index] = color;
            return;
        }
        double coverage = (texture.alphas() == null ? 1D : texture.alphas()[texel] / FULL_ALPHA) * opacity;
        pixels[index] = mix(color, pixels[index], coverage, 16) << 16 | mix(color, pixels[index], coverage, 8) << 8 | mix(color, pixels[index], coverage, 0);
    }

    private static int mix(int over, int under, double coverage, int shift) {
        return (int) Math.round((over >>> shift & 0xFF) * coverage + (under >>> shift & 0xFF) * (1 - coverage));
    }

    /** The pixels around the part of a face before the eye; null when it lies outside of the picture. */
    private int[] frame(List<Vec3> corners) {
        double left = Double.POSITIVE_INFINITY;
        double top = Double.POSITIVE_INFINITY;
        double farRight = Double.NEGATIVE_INFINITY;
        double bottom = Double.NEGATIVE_INFINITY;
        for (int index = 0; index < corners.size(); index++) {
            Vec3 from = corners.get(index);
            Vec3 to = corners.get((index + 1) % corners.size());
            double fromDepth = dot(from, ahead);
            double toDepth = dot(to, ahead);
            for (Vec3 corner : fromDepth > NEAREST == toDepth > NEAREST ? List.of(from) : List.of(from, from.plus(to.minus(from).times((NEAREST - fromDepth) / (toDepth - fromDepth))))) {
                double depth = dot(corner, ahead);
                if (depth >= NEAREST - EDGE) {
                    double x = width / 2D + dot(corner, right) / depth * focal;
                    double y = height / 2D - dot(corner, up) / depth * focal;
                    left = Math.min(left, x);
                    farRight = Math.max(farRight, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        int[] frame = {(int) Math.max(0, Math.floor(left)), (int) Math.max(0, Math.floor(top)), (int) Math.min(width - 1, Math.ceil(farRight)), (int) Math.min(height - 1, Math.ceil(bottom))};
        return left > farRight || frame[0] > frame[2] || frame[1] > frame[3] ? null : frame;
    }
}
