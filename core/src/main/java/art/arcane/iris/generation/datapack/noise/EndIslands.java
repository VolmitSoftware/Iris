package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** The outer islands of the End. */
public final class EndIslands {
    public static final Interval RANGE = Interval.of(-0.84375F, 0.5625F);
    private static final int SKIPPED_NUMBERS = 17292;
    private static final float THRESHOLD = -0.9F;

    private final SimplexNoise noise;

    public EndIslands(long seed) {
        LegacyRandom random = new LegacyRandom(seed);
        random.skip(SKIPPED_NUMBERS);
        noise = new SimplexNoise(random);
    }

    public float get(int blockX, int blockZ) {
        return (height(blockX / 8, blockZ / 8) - 8F) / 128F;
    }

    private float height(int sectionX, int sectionZ) {
        int chunkX = sectionX / 2;
        int chunkZ = sectionZ / 2;
        int insideX = sectionX % 2;
        int insideZ = sectionZ % 2;
        float height = -100F;
        for (int offsetX = -12; offsetX <= 12; offsetX++) {
            for (int offsetZ = -12; offsetZ <= 12; offsetZ++) {
                long islandX = chunkX + offsetX;
                long islandZ = chunkZ + offsetZ;
                if (islandX * islandX + islandZ * islandZ > 4096L && noise.get(islandX, islandZ) < THRESHOLD) {
                    float size = (Math.abs((float) islandX) * 3439F + Math.abs((float) islandZ) * 147F) % 13F + 9F;
                    float distanceX = insideX - offsetX * 2;
                    float distanceZ = insideZ - offsetZ * 2;
                    float value = 100F - (float) Math.sqrt(distanceX * distanceX + distanceZ * distanceZ) * size;
                    height = Math.max(height, Math.clamp(value, -100F, 80F));
                }
            }
        }
        return height;
    }
}
