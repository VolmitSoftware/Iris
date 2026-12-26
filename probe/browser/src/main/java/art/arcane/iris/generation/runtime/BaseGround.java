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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.function.Function;

/** The height of every block column before rivers and 3D terrain. */
public final class BaseGround {
    private static final int CORNERS = 1 << 17;
    private static final int SLOPE_RANGE = 3;

    private final BaseBiomes biomes;
    private final TerrainGenerators terrain;
    private final SharedCornerBounds corners;
    private final RegionLinks links;
    private final BaseHeights heights;
    private final ProceduralStream<Double> slopes;
    private final double fluid;
    private final boolean everyColumn;

    /**
     * @param owners the runtime that keeps the noise of a generator
     * @param former the ground before a file changed, or null; what the change left as it was is kept
     */
    public BaseGround(BaseNoise noise, BaseBiomes biomes, TerrainFiles files, Function<IrisGenerator, ? extends NoiseRuntime> owners,
                      BaseGround former) {
        this.biomes = biomes;
        terrain = TerrainGenerators.compile(biomes.reachable(), files::generator);
        links = new RegionLinks(biomes.regions, terrain, biomes.layout, biomes.continents);
        corners = former != null && former.biomes == biomes && sameInterpolation(former.terrain, terrain)
                ? former.corners : new SharedCornerBounds(CORNERS);
        heights = new BaseHeights(terrain, owners, biomes.focus == null ? noise.ground : unblended(noise.ground, biomes.focus), this::corner);
        slopes = ProceduralStream.ofDouble(heights::get).slope(SLOPE_RANGE);
        fluid = noise.ground.fluid();
        everyColumn = noise.ground.samplingStep() == 1;
    }

    // A focus biome is all that a blend would find around a column.
    private static BaseHeights.Ground unblended(BaseHeights.Ground ground, IrisBiome focus) {
        return new BaseHeights.Ground(ground.seed(), ground.boundsStep(), ground.samplingStep(), ground.fluid(), ground.top(),
                ground.overlay(), BaseBiomes.everywhere(focus));
    }

    /** The rise over the blocks next to a column. */
    ProceduralStream<Double> slopes() {
        return slopes;
    }

    /** The surface of the fluid above the bottom of the dimension. */
    double fluid() {
        return fluid;
    }

    /** The height of a column above the bottom of the dimension. */
    public double height(double x, double z) {
        return heights.get(x, z);
    }

    /** Fills in the height of every listed column above the bottom of the dimension. */
    public void heights(double[] xs, double[] zs, int size, double[] out) {
        if (!everyColumn) {
            for (int index = 0; index < size; index++) {
                out[index] = heights.get(xs[index], zs[index]);
            }
            return;
        }
        HeightScratch scratch = HeightScratch.POOL.borrow();
        try {
            heights.fill(scratch, xs, zs, size, out);
        } finally {
            HeightScratch.POOL.release(scratch);
        }
    }

    private GeneratorBounds corner(BoundsBlend blend, double cornerX, double cornerZ) {
        GeneratorBounds known = corners.get((int) cornerX, (int) cornerZ);
        if (known != null) {
            return known;
        }
        BaseBiomes.Places places = biomes.borrow();
        blend.begin();
        for (int group = 0; group < terrain.groups(); group++) {
            blend.add(terrain, group, cornerX, cornerZ, (linked, x, z) -> places.links(links, terrain, linked, (int) x, (int) z));
        }
        biomes.release(places);
        GeneratorBounds bounds = blend.result();
        corners.put((int) cornerX, (int) cornerZ, bounds);
        return bounds;
    }

    /** Whether the blended ranges of the same biomes stay what they are: they count generators in the order of the terrain. */
    private static boolean sameInterpolation(TerrainGenerators former, TerrainGenerators terrain) {
        if (former.size() != terrain.size()) {
            return false;
        }
        for (int index = 0; index < terrain.size(); index++) {
            IrisGenerator before = former.generators()[index];
            IrisGenerator now = terrain.generators()[index];
            if (!before.getLoadKey().equals(now.getLoadKey()) || !before.getInterpolator().equals(now.getInterpolator())) {
                return false;
            }
        }
        return true;
    }
}
