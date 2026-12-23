package art.arcane.iris.probe.cave;

/** Finished blocks of a square of chunks, with the biome of every cell and what carved it. Heights count from the world floor. */
public final class CaveVolume {
    /** One generated chunk, indexed {@code (y << 8) | (z << 4) | x}. A source of 0 means the cell was never carved. */
    public record Chunk(int chunkX, int chunkZ, int[] blocks, short[] biomes, short[] sources, int[] surface) {
    }

    private final int originX;
    private final int originZ;
    private final int width;
    private final int height;
    private final int minY;
    private final int[] blocks;
    private final short[] biomes;
    private final short[] sources;
    private final int[] surface;

    public CaveVolume(int centerChunkX, int centerChunkZ, int radius, int height, int minY) {
        this.originX = (centerChunkX - radius) << 4;
        this.originZ = (centerChunkZ - radius) << 4;
        this.width = (2 * radius + 1) << 4;
        this.height = height;
        this.minY = minY;
        this.blocks = new int[width * width * height];
        this.biomes = new short[blocks.length];
        this.sources = new short[blocks.length];
        this.surface = new int[width * width];
    }

    public void put(Chunk chunk) {
        int baseX = (chunk.chunkX() << 4) - originX;
        int baseZ = (chunk.chunkZ() << 4) - originZ;
        for (int z = 0; z < 16; z++) {
            System.arraycopy(chunk.surface(), z << 4, surface, (baseZ + z) * width + baseX, 16);
            for (int y = 0; y < height; y++) {
                int from = (y << 8) | (z << 4);
                int to = index(baseX, y, baseZ + z);
                System.arraycopy(chunk.blocks(), from, blocks, to, 16);
                System.arraycopy(chunk.biomes(), from, biomes, to, 16);
                System.arraycopy(chunk.sources(), from, sources, to, 16);
            }
        }
    }

    public int index(int x, int y, int z) {
        return (y * width + z) * width + x;
    }

    public boolean inside(int x, int y, int z) {
        return x >= 0 && x < width && z >= 0 && z < width && y >= 0 && y < height;
    }

    public int block(int index) {
        return blocks[index];
    }

    public int biome(int index) {
        return biomes[index];
    }

    public int source(int index) {
        return sources[index];
    }

    public int surface(int x, int z) {
        return surface[z * width + x];
    }

    public int originX() {
        return originX;
    }

    public int originZ() {
        return originZ;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int minY() {
        return minY;
    }
}
