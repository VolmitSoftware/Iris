package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class ServerPalette implements LandPalette {
    private final String dimension;
    private final LandDimension source;
    private final AtomicReferenceArray<NativeBlockState> states;
    private final AtomicReferenceArray<NativeBiome> biomes;

    ServerPalette(String dimension, LandDimension source) {
        this.dimension = dimension;
        this.source = source;
        states = new AtomicReferenceArray<>(source.states().size());
        biomes = new AtomicReferenceArray<>(source.biomes().size());
    }

    @Override
    public NativeBlockState state(int block) {
        NativeBlockState state = states.getAcquire(block);
        if (state == null) {
            String name = source.states().name(block);
            state = IrisPlatforms.get().registries().blockOrNull(name);
            if (state == null) {
                throw new LandMissingException(dimension, List.of("the block " + name));
            }
            states.setRelease(block, state);
        }
        return state;
    }

    @Override
    public NativeBiome biome(int biome) {
        NativeBiome known = biomes.getAcquire(biome);
        if (known == null) {
            String name = source.biomes().get(biome).id();
            known = IrisPlatforms.get().registries().biome(name);
            if (known == null) {
                throw new LandMissingException(dimension, List.of("the biome " + name));
            }
            biomes.setRelease(biome, known);
        }
        return known;
    }
}
