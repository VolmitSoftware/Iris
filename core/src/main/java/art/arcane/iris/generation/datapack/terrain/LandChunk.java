package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.biome.BiomeCells;
import art.arcane.iris.generation.datapack.material.BlockStates;

import java.util.Arrays;

/** The land that a {@link LandGenerator} just made. It fills the same chunk again for each call. */
public final class LandChunk implements LandBlocks {
    private static final int WIDTH = 16;

    private final BlockStates states;
    private final BiomeCells biomes;
    private final int minY;
    private final int height;
    private final int[] blocks;
    private final int[] tops = new int[WIDTH * WIDTH];
    private int[] updates = new int[64];
    private int updateCount;
    private int chunkX;
    private int chunkZ;

    LandChunk(BlockStates states, BiomeCells biomes, int minY, int height) {
        this.states = states;
        this.biomes = biomes;
        this.minY = minY;
        this.height = height;
        blocks = new int[WIDTH * WIDTH * height];
    }

    void clear(int chunkX, int chunkZ) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        Arrays.fill(blocks, BlockStates.AIR);
        Arrays.fill(tops, minY);
        updateCount = 0;
    }

    void set(int x, int blockY, int z, int block) {
        blocks[index(x, blockY, z)] = block;
        int column = x * WIDTH + z;
        tops[column] = Math.max(tops[column], blockY + 1);
    }

    void update(int x, int blockY, int z) {
        if (updateCount == updates.length) {
            updates = Arrays.copyOf(updates, updateCount * 2);
        }
        updates[updateCount++] = index(x, blockY, z);
    }

    private int index(int x, int blockY, int z) {
        return (x * WIDTH + z) * height + blockY - minY;
    }

    @Override
    public int x() {
        return chunkX;
    }

    @Override
    public int z() {
        return chunkZ;
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int height() {
        return height;
    }

    /** All blocks, by Y from the lowest, then Z, then X. */
    public int[] blocks() {
        return blocks;
    }

    @Override
    public int block(int x, int blockY, int z) {
        return blockY < minY || blockY >= minY + height ? BlockStates.AIR : blocks[index(x, blockY, z)];
    }

    @Override
    public int biome(int cellX, int cellY, int cellZ) {
        return biomes.cell(cellX, cellY, cellZ);
    }

    @Override
    public int surface(int x, int z) {
        return height(x, z, false);
    }

    @Override
    public int floor(int x, int z) {
        return height(x, z, true);
    }

    private int height(int x, int z, boolean solid) {
        int bottom = index(x, minY, z) - minY;
        int top = tops[x * WIDTH + z];
        while (top > minY) {
            int block = blocks[bottom + top - 1];
            if (solid ? states.blocksMotion(block) : !states.isAir(block)) {
                return top;
            }
            top--;
        }
        return minY;
    }

    @Override
    public void updates(UpdateConsumer consumer) {
        for (int i = 0; i < updateCount; i++) {
            int column = updates[i] / height;
            consumer.at(column / WIDTH, minY + updates[i] % height, column % WIDTH);
        }
    }

    /** A copy that stays as it is, small enough for caches. */
    public PackedLand pack() {
        return new PackedLand(this, biomes.height(), Arrays.copyOf(updates, updateCount));
    }
}
