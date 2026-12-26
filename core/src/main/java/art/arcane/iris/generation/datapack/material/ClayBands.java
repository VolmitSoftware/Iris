package art.arcane.iris.generation.datapack.material;

import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.random.GameRandom;

import java.util.Arrays;

/** The layers of coloured terracotta in badlands. */
final class ClayBands {
    private static final int COUNT = 192;

    private final int[] bands = new int[COUNT];
    private final NormalNoise offset;

    ClayBands(WorldNoise noise, BlockStates blocks) {
        offset = noise.noise(FixedNames.CLAY_BANDS);
        GameRandom random = noise.random().fromHashOf("minecraft:clay_bands");
        Arrays.fill(bands, blocks.id("minecraft:terracotta"));
        int orange = blocks.id("minecraft:orange_terracotta");
        for (int i = 0; i < COUNT; i++) {
            i += random.nextInt(5) + 1;
            if (i < COUNT) {
                bands[i] = orange;
            }
        }
        scatter(random, 1, blocks.id("minecraft:yellow_terracotta"));
        scatter(random, 2, blocks.id("minecraft:brown_terracotta"));
        scatter(random, 1, blocks.id("minecraft:red_terracotta"));
        int white = blocks.id("minecraft:white_terracotta");
        int gray = blocks.id("minecraft:light_gray_terracotta");
        int whites = random.nextIntBetweenInclusive(9, 15);
        int start = 0;
        for (int i = 0; i < whites && start < COUNT; i++) {
            bands[start] = white;
            if (start > 1 && random.nextBoolean()) {
                bands[start - 1] = gray;
            }
            if (start + 1 < COUNT && random.nextBoolean()) {
                bands[start + 1] = gray;
            }
            start += random.nextInt(16) + 4;
        }
    }

    private void scatter(GameRandom random, int width, int block) {
        int count = random.nextIntBetweenInclusive(6, 15);
        for (int i = 0; i < count; i++) {
            int height = width + random.nextInt(3);
            int start = random.nextInt(COUNT);
            Arrays.fill(bands, start, Math.min(start + height, COUNT), block);
        }
    }

    int shift(int blockX, int blockZ) {
        return Math.round(offset.get(blockX, 0D, blockZ) * 4F);
    }

    int block(int blockY, int shift) {
        int band = (blockY + shift + COUNT) % COUNT;
        if (band < 0) {
            throw new IllegalStateException("Bandlands do not reach down to " + blockY);
        }
        return bands[band];
    }
}
