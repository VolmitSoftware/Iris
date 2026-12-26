package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.decoration.OreBandsRuntime;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/** Puts the ores of the dimension and of the region into a datapack's land. In Iris' own ground the terrain stage does it. */
final class LandOres {
    private static final int WIDTH = 16;
    /** Ores that belong under a biome's layers begin this deep in land, which has no layers of Iris. */
    private static final int SOIL_DEPTH = 8;
    private static final String BEDROCK = "minecraft:bedrock";
    /** Packs lay these through the whole world as ores with a full chance. Land keeps its own rock. */
    private static final Set<String> ROCK = Set.of("minecraft:stone", "minecraft:deepslate", "minecraft:tuff", "minecraft:netherrack",
            "minecraft:blackstone", "minecraft:basalt", "minecraft:smooth_basalt", "minecraft:end_stone");

    private final LandRuntime land;
    private final IrisDimension dimension;
    private final PackRuntime runtime;
    private final RNG rng;
    private final int minHeight;
    private final Hunk<NativeBlockState> blocks;
    private IrisRegion region;
    private Ores surface;
    private Ores underground;

    /** @param seed the one of the terrain, so that ores go on over the border */
    LandOres(LandRuntime land, IrisDimension dimension, PackRuntime runtime, long seed, int minHeight, Hunk<NativeBlockState> blocks) {
        this.land = land;
        this.dimension = dimension;
        this.runtime = runtime;
        this.rng = new RNG(seed);
        this.minHeight = minHeight;
        this.blocks = blocks;
    }

    static boolean hasLand(@Nullable LandRuntime land, int chunkX, int chunkZ) {
        LandPlan.Reach reach = land == null ? LandPlan.Reach.IRIS : land.plan().reach(chunkX, chunkZ);
        return reach == LandPlan.Reach.MIXED || reach == LandPlan.Reach.LAND;
    }

    void write(int chunkX, int chunkZ, ChunkContext context) {
        if (dimension.isHideOresForHiddenOre()) {
            return;
        }
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                int blockX = (chunkX << 4) + x;
                int blockZ = (chunkZ << 4) + z;
                int owner = land.plan().owner(blockX, blockZ);
                if (owner != LandPlan.IRIS) {
                    choose(context.getRegion().get(x, z));
                    Land here = land.lands().get(owner);
                    column(x, z, blockX, blockZ, context.getRoundedHeight(x, z), here.source().minY() + here.offset() - minHeight);
                }
            }
        }
    }

    private void choose(IrisRegion next) {
        if (next != region) {
            region = next;
            surface = new Ores(runtime.oreBands(next.getSurfaceOreBands(), rng.getSeed()),
                    runtime.oreBands(dimension.getSurfaceOreBands(), rng.getSeed()));
            underground = new Ores(runtime.oreBands(next.getUndergroundOreBands(), rng.getSeed()),
                    runtime.oreBands(dimension.getUndergroundOreBands(), rng.getSeed()));
        }
    }

    private void column(int x, int z, int blockX, int blockZ, int ground, int bottom) {
        int rock = ground - SOIL_DEPTH;
        int highest = Math.min(blocks.getHeight() - 1, Math.max(Math.min(surface.highest(), ground), Math.min(underground.highest(), rock)));
        int lowest = Math.max(0, Math.min(surface.lowest(), underground.lowest()));
        for (int y = highest; y >= lowest; y--) {
            NativeBlockState host = blocks.get(x, y, z);
            if (host == null || !host.isSolid() || host.isOre() || BEDROCK.equals(IrisProceduralBlocks.materialKey(host))) {
                continue;
            }
            NativeBlockState ore = surface.at(blockX, y, blockZ, rng);
            if (ore == null && y <= rock) {
                ore = underground.at(blockX, y, blockZ, rng);
            }
            if (ore != null && (y < bottom || !ROCK.contains(IrisProceduralBlocks.materialKey(ore)))) {
                blocks.set(x, y, z, B.toDeepSlateOre(host, ore));
            }
        }
    }

    private record Ores(OreBandsRuntime region, OreBandsRuntime dimension) {
        private int highest() {
            return Math.max(region.hasOres() ? region.highestY() : -1, dimension.hasOres() ? dimension.highestY() : -1);
        }

        private int lowest() {
            return Math.min(region.hasOres() ? region.lowestY() : Integer.MAX_VALUE, dimension.hasOres() ? dimension.lowestY() : Integer.MAX_VALUE);
        }

        private NativeBlockState at(int x, int y, int z, RNG rng) {
            NativeBlockState ore = region.contains(y) ? region.generate(x, y, z, rng) : null;
            return ore == null && dimension.contains(y) ? dimension.generate(x, y, z, rng) : ore;
        }
    }
}
