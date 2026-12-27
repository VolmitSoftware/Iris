package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;

/** The water rasters of a chunk and its neighbours. A neighbour is planned only when a column of the chunk depends on it. */
final class RastersAround {
    private final int chunkX;
    private final int chunkZ;
    private final Source source;
    private final ChunkWaterRaster[] rasters;
    private boolean provisional;

    RastersAround(int chunkX, int chunkZ, Source source) {
        this(chunkX, chunkZ, source, new ChunkWaterRaster[9]);
    }

    RastersAround(int chunkX, int chunkZ, Source source, ChunkWaterRaster[] rasters) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.source = source;
        this.rasters = rasters;
    }

    ChunkWaterRaster own() {
        return at(chunkX << 4, chunkZ << 4);
    }

    /** The raster of the chunk that holds a block, which counts as empty while it is not planned. */
    ChunkWaterRaster at(int blockX, int blockZ) {
        int slot = ((blockZ >> 4) - chunkZ + 1) * 3 + (blockX >> 4) - chunkX + 1;
        ChunkWaterRaster raster = rasters[slot];
        if (raster == null) {
            raster = source.raster(blockX >> 4, blockZ >> 4);
            rasters[slot] = raster;
        }
        provisional |= raster.provisional();
        return raster;
    }

    /** Whether something read so far stood in for water that is not planned yet. */
    boolean provisional() {
        return provisional;
    }

    @FunctionalInterface
    interface Source {
        ChunkWaterRaster raster(int chunkX, int chunkZ);
    }
}
