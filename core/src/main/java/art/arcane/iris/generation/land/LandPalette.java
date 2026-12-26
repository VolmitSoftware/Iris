package art.arcane.iris.generation.land;

import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/** The blocks and biomes of a land as the server knows them. One that it does not have throws {@link LandMissingException}. */
public interface LandPalette {
    /** @param block a number of the land's {@code states()} */
    NativeBlockState state(int block);

    /** @param biome a number of the land's {@code biomes()} */
    NativeBiome biome(int biome);
}
