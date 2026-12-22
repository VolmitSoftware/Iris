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

package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.engine.HydrologyPlanPreview;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.mantle.StudioFalls;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.studio.render.IrisRenderer;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the fluid block behind every water pixel of a rivers tile.
 */
final class StudioWaterMaterials {
    private static final int MAX_PALETTE = 65535;

    private final Engine engine;
    private final IrisComplex complex;
    private final HydrologyRuntime runtime;
    private final BufferedImage plain;
    private final int size;
    private final double left;
    private final double top;
    private final double step;
    private final ByteBuffer indices;
    private final double[] distance;
    private final Map<String, Integer> palette = new LinkedHashMap<>();
    private final Set<Long> lakes = new HashSet<>();

    private StudioWaterMaterials(Engine engine, BufferedImage plain, int size, double left, double top, double step) {
        this.engine = engine;
        this.complex = engine.getComplex();
        this.runtime = complex.getHydrologyRuntime();
        this.plain = plain;
        this.size = size;
        this.left = left;
        this.top = top;
        this.step = step;
        this.indices = ByteBuffer.allocate(size * size * 2);
        this.distance = new double[size * size];
    }

    static List<String> write(Engine engine, BufferedImage plain, Set<Integer> featureColors, StudioPools.Projection pools,
                              int size, double left, double top, double step) throws IOException {
        if (!engine.getComplex().getHydrologyRuntime().enabled()) {
            return List.of();
        }
        StudioWaterMaterials materials = new StudioWaterMaterials(engine, plain, size, left, top, step);
        materials.surface();
        materials.pools(pools, featureColors);
        if (!materials.palette.isEmpty()) {
            Files.write(Path.of("water.bin"), materials.indices.array());
        }
        return List.copyOf(materials.palette.keySet());
    }

    private void surface() {
        int right = (int) Math.ceil(left + size * step) - 1;
        int bottom = (int) Math.ceil(top + size * step) - 1;
        HydrologyPlanPreview plan = runtime.planPreview((int) Math.floor(left), (int) Math.floor(top), right, bottom);
        plan.lakes().forEach(lake -> lakes.add(lake.id()));
        // The preview scope keeps this lookup from starting generation.
        try (HydrologyRuntime.PreviewScope ignored = runtime.preview()) {
            for (int cz = (int) Math.floor(top) >> 4; cz <= (bottom >> 4); cz++) {
                for (int cx = (int) Math.floor(left) >> 4; cx <= (right >> 4); cx++) {
                    ChunkWaterRaster raster = runtime.rasterSnapshot(cx, cz);
                    if (!raster.provisional() && !raster.empty()) {
                        chunk(cx, cz, raster);
                    }
                }
            }
        }
    }

    private void chunk(int cx, int cz, ChunkWaterRaster raster) {
        String[] falls = StudioFalls.surface(engine, cx, cz, raster);
        for (int dz = 0; dz < 16; dz++) {
            int z = (cz << 4) + dz;
            int j0 = Math.max(0, (int) Math.floor((z - top) / step));
            int j1 = Math.min(size, (int) Math.ceil((z + 1 - top) / step));
            if (j0 >= j1) {
                continue;
            }
            for (int dx = 0; dx < 16; dx++) {
                if (raster.fluid(dx, dz) == null) {
                    continue;
                }
                int x = (cx << 4) + dx;
                int i0 = Math.max(0, (int) Math.floor((x - left) / step));
                int i1 = Math.min(size, (int) Math.ceil((x + 1 - left) / step));
                if (i0 >= i1) {
                    continue;
                }
                HydrologyFeatureType feature = feature(raster, dx, dz);
                if (feature == null) {
                    continue;
                }
                int color = IrisRenderer.hydrologyFeatureColor(feature) & 0xffffff;
                int id = 0;
                for (int j = j0; j < j1; j++) {
                    for (int i = i0; i < i1; i++) {
                        if (!wins(x, z, i, j, color)) {
                            continue;
                        }
                        if (id == 0) {
                            String key = falls == null ? null : falls[dz * 16 + dx];
                            id = paletteId(key == null ? complex.resolveWaterFluid(x, z).key() : key);
                        }
                        distance[j * size + i] = distance(x, z, i, j);
                        indices.putShort((j * size + i) * 2, (short) id);
                    }
                }
            }
        }
    }

    // Iris ranks every feature a pixel touches, so only a block of the feature that coloured it may name its fluid.
    private boolean wins(int x, int z, int i, int j, int color) {
        if ((plain.getRGB(i, j) & 0xffffff) != color) {
            return false;
        }
        // Inverse division can round up at fractional zoom; WaterMap samples half-open bounds.
        double u = left + i * step;
        double v = top + j * step;
        if (x + 1 <= u || x >= left + (i + 1) * step || z + 1 <= v || z >= top + (j + 1) * step) {
            return false;
        }
        int index = j * size + i;
        return indices.getShort(index * 2) == 0 || distance[index] > distance(x, z, i, j);
    }

    private double distance(int x, int z, int i, int j) {
        double a = x + .5 - (left + i * step + step / 2);
        double b = z + .5 - (top + j * step + step / 2);
        return a * a + b * b;
    }

    private HydrologyFeatureType feature(ChunkWaterRaster raster, int dx, int dz) {
        return switch (raster.role(dx, dz)) {
            case CHANNEL -> runtime.channelType(raster.tier(dx, dz));
            case POND -> lakes.contains(raster.featureId(dx, dz)) ? HydrologyFeatureType.LAKE : HydrologyFeatureType.POND;
            case INLET -> HydrologyFeatureType.SEA_INLET;
            case MOUTH -> HydrologyFeatureType.MOUTH;
            case WATERFALL -> HydrologyFeatureType.WATERFALL;
            case CASCADE -> HydrologyFeatureType.CASCADE;
            default -> null;
        };
    }

    // A surface feature without a fluid sample, such as a dam, still hides the pool below it.
    private void pools(StudioPools.Projection pools, Set<Integer> featureColors) {
        BitSet wet = pools.wet();
        for (int i = wet.nextSetBit(0); i >= 0; i = wet.nextSetBit(i + 1)) {
            if (featureColors.contains(plain.getRGB(i % size, i / size) & 0xffffff)) {
                continue;
            }
            indices.putShort(i * 2, (short) paletteId(pools.lava().get(i) ? "minecraft:lava" : "minecraft:water"));
        }
    }

    private int paletteId(String key) {
        int id = palette.computeIfAbsent(key, name -> palette.size() + 1);
        if (id > MAX_PALETTE) {
            throw new IllegalStateException("Water material palette overflow");
        }
        return id;
    }
}
