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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.BaseBiomes;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;

import java.util.Arrays;

/** The ground of a world with the 3D terrain of its biomes. Several threads may ask. */
final class SolidGround {
    private final PreviewWorld world;
    private final Terrain3DRuntime terrain;
    private final int height;

    SolidGround(PreviewWorld world, IrisDimension dimension, PreviewRuntime runtime, long seed) {
        this.world = world;
        height = dimension.getMaxHeight() - dimension.getMinHeight();
        terrain = new Terrain3DRuntime(new Terrain3DRuntime.Sources(new Heights(), this::biome),
                new Terrain3DRuntime.Options(new SeedManager(seed).getTerrain(), height, dimension.getFluidHeight(), runtime, true));
    }

    /** What {@link PreviewWorld#solids} says. */
    int[] solids(int x, int z, int width, int depth) {
        int[] runs = new int[width * depth * 3];
        int size = 0;
        int[] xs = new int[width];
        int[] zs = new int[width];
        for (int row = 0; row < depth; row++) {
            for (int index = 0; index < width; index++) {
                xs[index] = x + index;
                zs[index] = z + row;
            }
            terrain.prepare(xs, zs, 0, width);
            for (int index = 0; index < width; index++) {
                Terrain3DColumn column = column(xs[index], zs[index]);
                int spans = column.spanCount();
                if (size + 1 + spans * 2 > runs.length) {
                    runs = Arrays.copyOf(runs, runs.length * 2 + spans * 2);
                }
                runs[size++] = spans;
                for (int span = 0; span < spans; span++) {
                    runs[size++] = column.ceiling(span);
                    runs[size++] = column.floor(span);
                }
            }
        }
        return Arrays.copyOf(runs, size);
    }

    private Terrain3DColumn column(int x, int z) {
        WorldLand.View shown = world.land == null ? null : world.land.view(1D);
        if (shown != null && shown.region(x, z) != null) {
            double[] ground = new double[1];
            shown.heights(new double[]{x}, new double[]{z}, 1, ground);
            return Terrain3DColumn.unshaped(ground[0], height);
        }
        Terrain3DColumn column = terrain.column(x, z);
        if (shown == null) {
            return column;
        }
        double top = column.shaped() ? column.topY() : column.baseHeight();
        double bent = shown.bent(x, z, top);
        return column.shaped() ? column.displaced((int) Math.round(bent) - column.topY(), height) : Terrain3DColumn.unshaped(bent, height);
    }

    private IrisBiome biome(int x, int z) {
        BaseBiomes.Places places = world.biomes.borrow();
        try {
            return world.surface.surface(places, world.ground, x, z, world.ground.height(x, z));
        } finally {
            world.biomes.release(places);
        }
    }

    private final class Heights implements Terrain3DRuntime.BaseHeightSource {
        @Override
        public double sample(int x, int z) {
            return world.ground.height(x, z);
        }

        @Override
        public void sample(int[] xs, int[] zs, int count, double[] heights) {
            world.ground.heights(Arrays.stream(xs, 0, count).asDoubleStream().toArray(),
                    Arrays.stream(zs, 0, count).asDoubleStream().toArray(), count, heights);
        }
    }
}
