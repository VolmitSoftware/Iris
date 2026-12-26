/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.studio.render;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.locator.LandBiomeSampler;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/** Draws a square of the world in the colours of its surface biomes. */
public final class IrisRenderer {
    private static final int NO_BIOME_COLOR = 0xFF000000;

    private final Engine engine;

    public IrisRenderer(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    public BufferedImage render(double sx, double sz, double size, int resolution) {
        if (!Double.isFinite(sx) || !Double.isFinite(sz) || !Double.isFinite(size) || size <= 0D) {
            throw new IllegalArgumentException("Vision render coordinates and size must be finite");
        }
        if (resolution < 1) {
            throw new IllegalArgumentException("Vision render resolution must be positive");
        }
        BufferedImage image = new BufferedImage(resolution, resolution, BufferedImage.TYPE_INT_RGB);
        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        double step = size / resolution;
        ProceduralStream<IrisBiome> biomes = engine.getComplex().getTrueBiomeStream();
        LandBiomeSampler land = LandBiomeSampler.of(engine);
        Map<IrisBiome, Integer> colors = new IdentityHashMap<>();
        int groupSize = sampleGroup(step, resolution);

        for (int groupZ = 0; groupZ < resolution; groupZ += groupSize) {
            int maximumZ = Math.min(resolution, groupZ + groupSize);
            for (int groupX = 0; groupX < resolution; groupX += groupSize) {
                int maximumX = Math.min(resolution, groupX + groupSize);
                for (int pixelZ = groupZ; pixelZ < maximumZ; pixelZ++) {
                    double z = sz + step * pixelZ;
                    for (int pixelX = groupX; pixelX < maximumX; pixelX++) {
                        double x = sx + step * pixelX;
                        IrisBiome landBiome = land == null ? null : land.surface((int) Math.floor(x), (int) Math.floor(z));
                        IrisBiome biome = landBiome == null ? biomes.get(x, z) : landBiome;
                        pixels[pixelZ * resolution + pixelX] = biome == null ? NO_BIOME_COLOR
                                : colors.computeIfAbsent(biome, drawn -> drawn.getColor(engine, RenderType.BIOME).getRGB());
                    }
                }
            }
        }
        return image;
    }

    // Samples lie in groups the size of a stream cache cell, so each cell is filled once.
    static int sampleGroup(double step, int resolution) {
        double absoluteStep = Math.abs(step);
        if (!Double.isFinite(absoluteStep) || absoluteStep <= 0D) {
            return 1;
        }
        return Math.max(1, Math.min(resolution, (int) Math.floor(16D / absoluteStep)));
    }
}
