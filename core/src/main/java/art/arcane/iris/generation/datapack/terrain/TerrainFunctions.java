package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.biome.BiomeCells;
import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;

/** The functions of noise settings as steps of one program. */
record TerrainFunctions(Aquifer.Steps aquifers, BiomeCells.Climate climate, int surfaceLevel, int finalDensity) {
    static TerrainFunctions compile(NoiseSettings settings, DensityCompiler compiler) {
        Json router = settings.router();
        Json aquifers = settings.aquifers();
        try {
            Aquifer.Steps steps = aquifers == null ? null : new Aquifer.Steps(step(compiler, aquifers, "barrier"),
                    step(compiler, aquifers, "fluid_level_floodedness"), step(compiler, aquifers, "fluid_level_spread"),
                    step(compiler, aquifers, "lava"), step(compiler, aquifers, "exclusion"), step(compiler, aquifers, "surface_level"));
            return new TerrainFunctions(steps, BiomeCells.Climate.compile(router, compiler), step(compiler, router, "chunk_surface_level"),
                    step(compiler, router, "final_density"));
        } catch (IllegalArgumentException error) {
            throw new DatapackException(settings.origin() + ": " + error.getMessage(), error);
        }
    }

    private static int step(DensityCompiler compiler, Json functions, String name) {
        try {
            return compiler.compile(compiler.parse(functions.need(name)));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(name + ": " + error.getMessage(), error);
        }
    }
}
