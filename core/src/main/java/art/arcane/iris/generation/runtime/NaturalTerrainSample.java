package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

/** A chunk's natural terrain as generation produced it, before content stages change any block. */
public record NaturalTerrainSample(
        int x,
        int z,
        Hunk<NativeBlockState> blocks,
        Hunk<NativeBiome> biomes,
        int minimumY,
        ChunkContext context,
        PlatformSource platform
) {
}
