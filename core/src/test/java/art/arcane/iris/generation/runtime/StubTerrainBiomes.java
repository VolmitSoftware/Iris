package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;

/** Terrain biomes for bounds sampling tests: only the base biome stream is readable, and it can be swapped. */
final class StubTerrainBiomes implements TerrainBiomes {
    private ProceduralStream<IrisBiome> baseBiomes;

    StubTerrainBiomes(ProceduralStream<IrisBiome> baseBiomes) {
        this.baseBiomes = baseBiomes;
    }

    void setBaseBiomes(ProceduralStream<IrisBiome> baseBiomes) {
        this.baseBiomes = baseBiomes;
    }

    @Override
    public ProceduralStream<IrisBiome> baseBiomes() {
        return baseBiomes;
    }

    @Override
    public IrisRegion region(double x, double z) {
        throw new UnsupportedOperationException();
    }

    @Override
    public InferredType baseType(IrisRegion region, double x, double z) {
        throw new UnsupportedOperationException();
    }

    @Override
    public IrisBiome pickedBiome(IrisRegion region, InferredType type, double x, double z) {
        throw new UnsupportedOperationException();
    }

    @Override
    public IrisBiome implode(IrisBiome biome, double x, double z) {
        throw new UnsupportedOperationException();
    }

    @Override
    public IrisBiome focusedBiome(double x, double z) {
        throw new UnsupportedOperationException();
    }
}
