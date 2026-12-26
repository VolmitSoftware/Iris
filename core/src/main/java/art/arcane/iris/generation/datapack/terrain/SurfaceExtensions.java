package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.random.GameRandom;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

/** Land that the game adds by the id of a biome: pillars in eroded badlands and icebergs in frozen oceans. */
final class SurfaceExtensions {
    private static final String ERODED_BADLANDS = "minecraft:eroded_badlands";
    private static final String FROZEN_OCEAN = "minecraft:frozen_ocean";
    private static final String DEEP_FROZEN_OCEAN = "minecraft:deep_frozen_ocean";

    private final int seaLevel;
    private final PositionalRandom random;
    private final BlockStates blocks;
    private final int packedIce;
    private final int snow;
    private final NormalNoise pillar;
    private final NormalNoise pillarRoof;
    private final NormalNoise badlands;
    private final NormalNoise iceberg;
    private final NormalNoise icebergRoof;
    private final NormalNoise ice;

    SurfaceExtensions(WorldNoise noise, BlockStates blocks, int seaLevel) {
        this.seaLevel = seaLevel;
        this.blocks = blocks;
        random = noise.random();
        packedIce = blocks.id("minecraft:packed_ice");
        snow = blocks.id("minecraft:snow_block");
        pillar = noise.noise(FixedNames.BADLANDS_PILLAR);
        pillarRoof = noise.noise(FixedNames.BADLANDS_PILLAR_ROOF);
        badlands = noise.noise(FixedNames.BADLANDS_SURFACE);
        iceberg = noise.noise(FixedNames.ICEBERG_PILLAR);
        icebergRoof = noise.noise(FixedNames.ICEBERG_PILLAR_ROOF);
        ice = noise.noise(FixedNames.ICEBERG_SURFACE);
    }

    static boolean hasPillars(LandBiome biome) {
        return biome.id().equals(ERODED_BADLANDS);
    }

    static boolean hasIcebergs(LandBiome biome) {
        return biome.id().equals(FROZEN_OCEAN) || biome.id().equals(DEEP_FROZEN_OCEAN);
    }

    private static double rising(NormalNoise surface, NormalNoise pillars, double scale, int blockX, int blockZ) {
        return Math.min(Math.abs(surface.get(blockX, 0D, blockZ) * 8.25D), pillars.get(blockX * scale, 0D, blockZ * scale) * 15F);
    }

    /** Fills a column of rock up to the height of a pillar, unless water lies on it, and gives the index of its highest block. */
    int raisePillar(Substance rock, int x, int z) {
        int highest = rock.top(x, z);
        int blockX = rock.volume().blockX(x);
        int blockZ = rock.volume().blockZ(z);
        double rise = rising(badlands, pillar, 0.2D, blockX, blockZ);
        if (rise <= 0D) {
            return highest;
        }
        double roof = Math.abs(pillarRoof.get(blockX * 0.75D, 0D, blockZ * 0.75D) * 1.5D);
        double top = 64D + Math.min(rise * rise * 2.5D, Math.ceil(roof * 50D) + 24D);
        int start = Math.min((int) Math.floor(top) - rock.volume().minY(), rock.volume().sizeY() - 1);
        if (highest + 1 > start) {
            return highest;
        }
        int bottom = rock.volume().index(x, 0, z);
        for (int y = start; y >= 0; y--) {
            int block = rock.block(bottom + y);
            if (block == Substance.SOLID) {
                break;
            }
            if (blocks.isWater(block)) {
                return highest;
            }
        }
        for (int y = start; y >= 0 && rock.block(bottom + y) == BlockStates.AIR; y--) {
            rock.setSolid(bottom + y);
            highest = Math.max(highest, y);
        }
        return highest;
    }

    /** One finished column. */
    interface Column {
        int block(int blockY);

        void set(int blockY, int block);
    }

    /** @param height the height over the highest block before anything was added */
    void addIceberg(Column column, LandBiome biome, int blockX, int blockZ, int height, int lowestSurface) {
        double rise = rising(ice, iceberg, 1.28D, blockX, blockZ);
        if (rise <= 1.8D) {
            return;
        }
        double roof = Math.abs(icebergRoof.get(blockX * 1.17D, 0D, blockZ * 1.17D) * 1.5D);
        double size = Math.min(rise * rise * 1.2D, Math.ceil(roof * 40D) + 14D);
        if (biome.meltsIcebergs(blockX, blockZ, seaLevel)) {
            size -= 2D;
        }
        if (size <= 2D) {
            return;
        }
        int bottom = (int) (seaLevel - size - 7D);
        int top = (int) (size + seaLevel);
        GameRandom chances = random.at(blockX, 0, blockZ);
        int snowDepth = 2 + chances.nextInt(4);
        int snowAbove = seaLevel + 18 + chances.nextInt(10);
        int layers = 0;
        for (int y = Math.max(height, top + 1); y >= lowestSurface; y--) {
            int block = column.block(y);
            if (blocks.isAir(block) && y < top && chances.nextDouble() > 0.01D
                    || blocks.isWater(block) && y > bottom && y < seaLevel && chances.nextDouble() > 0.15D) {
                boolean snowy = layers <= snowDepth && y > snowAbove;
                column.set(y, snowy ? snow : packedIce);
                if (snowy) {
                    layers++;
                }
            }
        }
    }
}
