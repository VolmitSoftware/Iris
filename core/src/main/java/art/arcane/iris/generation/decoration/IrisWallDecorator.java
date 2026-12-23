package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineAssignedComponent;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;

/**
 * Hangs {@link IrisDecorationPart#WALL} decorators on the side faces of a cave. Every spot rolls from its own position and
 * only writes in its own column, so chunk borders and generation order leave no trace.
 */
public class IrisWallDecorator extends EngineAssignedComponent {
    private final long seed;
    private final RNG partRNG;

    public IrisWallDecorator(Engine engine) {
        super(engine, "Wall Decorator");
        this.seed = DecoratorCore.partSeed(getSeed(), IrisDecorationPart.WALL);
        this.partRNG = new RNG(seed);
    }

    /** The solid blocks beside the open cave blocks of one chunk, as they stood before any decorator ran. */
    public interface Walls {
        /** The sides of an open block that may have a wall, as {@link WallSide#bit()} flags. None when nothing may hang there. */
        int sides(int x, int y, int z);

        /** The wall block on one of those sides, or null when it turns out not to be solid. */
        NativeBlockState block(int x, int y, int z, WallSide side);
    }

    /**
     * Decorates one open block.
     *
     * @param floor   the lowest open block of its cave column
     * @param ceiling the highest open block of its cave column
     */
    public void decorate(Hunk<NativeBlockState> output, Walls walls, IrisBiome biome, int x, int y, int z, int worldX, int worldZ,
                         int floor, int ceiling) {
        if (biome.getDecoratorBucket(IrisDecorationPart.WALL).length == 0) {
            return;
        }
        Medium medium = Medium.of(output.get(x, y, z));
        if (medium == Medium.TAKEN) {
            return;
        }
        PackRuntime runtime = PackRuntime.of(getEngine(), getData());
        int height = ceiling - floor + 1;
        long roll = mix(seed ^ BlockPosition.toLong(worldX, y, worldZ));
        IrisDecorator decorator = pick(biome, runtime, worldX, y, worldZ, y - floor, height, roll);
        if (decorator == null) {
            return;
        }
        try {
            hang(new Spot(output, walls, decorator, runtime, x, z, worldX, worldZ, floor, height, medium), y, roll);
        } catch (Throwable e) {
            DecoratorCore.skip(e, decorator, getData(), worldX, y, worldZ, biome);
        }
    }

    private IrisDecorator pick(IrisBiome biome, PackRuntime runtime, int worldX, int y, int worldZ, int above, int height, long roll) {
        IrisDecorator[] bucket = biome.getDecoratorBucket(IrisDecorationPart.WALL);
        DecoratorRuntime[] runtimes = runtime.biome(biome).decorators(IrisDecorationPart.WALL);
        IrisDecorator picked = null;
        long draw = roll;
        int count = 0;
        for (int index = 0; index < bucket.length; index++) {
            IrisDecorator decorator = bucket[index];
            try {
                if (!decorator.getHeadroom().allows(height) || !decorator.getWallBand().allows(above, height)
                        || !decorator.passesChanceGate(partRNG, worldX, y, worldZ, runtimes[index])) {
                    continue;
                }
                count++;
                draw = mix(draw);
                if (Long.remainderUnsigned(draw, count) == 0) {
                    picked = decorator;
                }
            } catch (Throwable e) {
                DecoratorCore.skip(e, decorator, runtime.data(), worldX, y, worldZ, biome);
            }
        }
        return picked;
    }

    private void hang(Spot spot, int top, long roll) {
        WallSide side = pickSide(spot.carryingSides(top), roll);
        if (side == null) {
            return;
        }
        IrisDecorator decorator = spot.decorator();
        PackRuntime runtime = spot.runtime();
        int stack = DecoratorCore.limitStack(decorator, decorator.getHeight(partRNG, spot.worldX(), top, spot.worldZ(), runtime), spot.height());
        int length = 1;
        while (length < stack && spot.continues(top - length, side)) {
            length++;
        }
        for (int i = 0; i < length; i++) {
            int y = top - i;
            boolean end = decorator.isStacking() && (length == 1 ? 1D : ((double) i) / (length - 1)) >= decorator.getTopThreshold();
            NativeBlockState block = decorator.pickWallBlock(partRNG, runtime, spot.worldX(), y, spot.worldZ(), end);
            if (B.isAir(block) || IrisSurfaceDecorator.isAquaticPlacement(block) != (spot.medium() == Medium.WATER)) {
                return;
            }
            NativeBlockState hung = WallBlocks.attach(block, spot.carryingSides(y), side);
            if (hung == null) {
                IrisLogging.warnOnce("wall-decorator:" + block.key(), "Wall decorators cannot place " + block.key()
                        + " because it does not hang on walls");
                return;
            }
            spot.output().set(spot.x(), y, spot.z(), IrisProceduralBlocks.normalizeWaterlogging(hung, spot.output().get(spot.x(), y, spot.z()), true));
        }
    }

    private static WallSide pickSide(int sides, long roll) {
        int skip = sides == 0 ? 0 : (int) Long.remainderUnsigned(roll, Integer.bitCount(sides));
        for (WallSide side : WallSide.ALL) {
            if ((sides & side.bit()) != 0 && skip-- == 0) {
                return side;
            }
        }
        return null;
    }

    private static long mix(long value) {
        long mixed = value + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }

    private enum Medium {
        AIR,
        WATER,
        TAKEN;

        private static Medium of(NativeBlockState state) {
            return B.isAir(state) ? AIR : state.isWater() ? WATER : TAKEN;
        }
    }

    /** One decorator in one cave column. */
    private record Spot(Hunk<NativeBlockState> output, Walls walls, IrisDecorator decorator, PackRuntime runtime, int x, int z,
                        int worldX, int worldZ, int floor, int height, Medium medium) {
        /** The sides whose wall can carry a block and is allowed by the decorator's lists. */
        private int carryingSides(int y) {
            int sides = walls.sides(x, y, z);
            int carrying = 0;
            IrisData data = runtime.data();
            for (WallSide side : WallSide.ALL) {
                if ((sides & side.bit()) == 0) {
                    continue;
                }
                NativeBlockState wall = walls.block(x, y, z, side);
                if (WallBlocks.isSturdy(wall) && DecoratorCore.allowsSurface(decorator, wall, data)) {
                    carrying |= side.bit();
                }
            }
            return carrying;
        }

        private boolean continues(int y, WallSide side) {
            return y >= floor && decorator.getWallBand().allows(y - floor, height)
                    && Medium.of(output.get(x, y, z)) == medium && (carryingSides(y) & side.bit()) != 0;
        }
    }
}
