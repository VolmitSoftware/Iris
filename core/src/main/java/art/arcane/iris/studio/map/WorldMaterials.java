package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.studio.map.SurfaceAtlas.Material;
import art.arcane.volmlib.util.math.RNG;

/** Samples just the exposed strata. No live chunk reads or generation. */
final class WorldMaterials {
    private static final int DEPTH = 4;
    private final Material[][] strata;

    WorldMaterials(int size, boolean detailed) {
        strata = new Material[detailed ? DEPTH + 1 : 1][size];
    }

    void sample(Engine engine, TerrainGrid grid, float[] heights, int[] colors) {
        var complex = engine.getComplex();
        var runtime = PackRuntime.of(engine);
        var random = new RNG(engine.getSeedManager().getTerrain());
        var atlas = SurfaceAtlas.shared();
        for (int row = 0; row < grid.rows(); row++) {
            int z = grid.originZ() + row * grid.step();
            for (int col = 0; col < grid.columns(); col++) {
                int x = grid.originX() + col * grid.step();
                int index = row * grid.columns() + col;
                heights[index] = (float) complex.getHeightStream().getDouble(x, z);
                if (!Float.isFinite(heights[index])) continue;
                var biome = complex.getTrueBiomeStream().get(x, z);
                var layers = biome.generateLayers(engine.getDimension(), x, z, random,
                        Math.min(DEPTH, strata.length), (int) Math.floor(heights[index]), runtime, complex);
                Material rock = null;
                for (int depth = 0; depth < strata.length; depth++) {
                    var state = depth < DEPTH && depth < layers.size() ? layers.get(depth) : null;
                    if (state == null || state.isAir()) {
                        if (rock == null) rock = atlas.material(complex.getRockStream().get(x, z));
                        strata[depth][index] = rock;
                    } else {
                        strata[depth][index] = atlas.material(state);
                    }
                }
                colors[index] = strata[0][index].average();
            }
        }
    }

    Material at(int index, int depth) {
        return strata[Math.min(strata.length - 1, depth)][index];
    }
}
