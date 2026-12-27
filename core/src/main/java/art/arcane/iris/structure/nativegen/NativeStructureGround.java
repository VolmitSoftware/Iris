package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;

/** Keeps the surface structures of the game, of mods and of datapacks off land that is too steep for them. */
public final class NativeStructureGround {
    /** How far the terrain fitting raises or lowers the land under a structure. A greater step would stay open below it. */
    private static final int FITTED = 6;
    private static final int REACH = 12;
    private static final int STEP = 6;
    /** How far from the ground a start still counts as standing on it. */
    private static final int STANDING = 8;
    /** Biomes are asked for at the corner of a cell of four blocks, the start lies anywhere in it. */
    private static final int CELL = 3;

    private NativeStructureGround() {
    }

    /**
     * Whether a structure that asks for its biome here would hang over a slope. Only the generator asks inside a context, so
     * a question from outside gets the biome itself.
     */
    public static boolean refuses(Engine engine, int blockX, int blockY, int blockZ) {
        return IrisContext.get() != null && isTooSteep(engine, blockX, blockY - engine.getMinHeight(), blockZ);
    }

    private static boolean isTooSteep(Engine engine, int blockX, int internalY, int blockZ) {
        int fluid = engine.getDimension().getFluidHeight();
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int x = 0; x <= CELL; x += CELL) {
            for (int z = 0; z <= CELL; z += CELL) {
                int ground = Engine.hostHeight(engine, blockX + x, blockZ + z, true);
                lowest = Math.min(lowest, ground);
                highest = Math.max(highest, ground);
            }
        }
        if (highest < fluid || internalY < lowest - STANDING || internalY > highest + STANDING) {
            return false;
        }
        int ground = land(engine, fluid, blockX, blockZ);
        for (int x = -REACH; x <= REACH; x += STEP) {
            for (int z = -REACH; z <= REACH; z += STEP) {
                boolean corner = x * x + z * z >= 2 * REACH * REACH;
                if (!corner && Math.abs(land(engine, fluid, blockX + x, blockZ + z) - ground) > FITTED) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int land(Engine engine, int fluid, int blockX, int blockZ) {
        return Math.max(fluid, Engine.hostHeight(engine, blockX, blockZ, true));
    }
}
