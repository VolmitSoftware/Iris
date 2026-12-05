package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.decoration.DecorationColumn;
import art.arcane.iris.generation.decoration.DecoratorPlatformHooks;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;

/**
 * Reattaches vines and lichen to the faces their neighbours can hold and answers which surfaces carry a decoration,
 * using the Bukkit block data the Bukkit platform places.
 */
public final class BukkitDecoratorHooks implements DecoratorPlatformHooks.FaceFixer, DecoratorPlatformHooks.SurfaceSturdiness {
    private static final String VINE = "minecraft:vine";
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final BlockFace[] CARTESIAN = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST,
            BlockFace.UP, BlockFace.DOWN};

    @Override
    public NativeBlockState fixFaces(NativeBlockState state, DecorationColumn column, int y, EngineMantle mantle) {
        BlockData cloned = ((BlockData) state.nativeHandle()).clone();
        MultipleFacing facing = (MultipleFacing) cloned;
        if (keepSupportedSides(facing, VINE.equals(IrisProceduralBlocks.materialKey(state)), column, y, mantle)) {
            return BukkitBlockState.of(cloned);
        }
        for (BlockFace face : facing.getFaces()) {
            facing.setFace(face, false);
        }

        boolean found = false;
        for (BlockFace face : CARTESIAN) {
            if (facing.getAllowedFaces().contains(face) && sturdy(face, column, y, mantle)) {
                found = true;
                facing.setFace(face, true);
            }
        }
        if (!found) {
            BlockFace fallback = facing.getAllowedFaces().contains(BlockFace.DOWN) ? BlockFace.DOWN : BlockFace.UP;
            if (facing.getAllowedFaces().contains(fallback)) {
                facing.setFace(fallback, true);
            }
        }
        return BukkitBlockState.of(cloned);
    }

    private static boolean keepSupportedSides(MultipleFacing facing, boolean vine, DecorationColumn column, int y,
                                              EngineMantle mantle) {
        boolean ceiling = sturdy(BlockFace.UP, column, y, mantle);
        boolean side = false;
        for (BlockFace face : SIDES) {
            if (!facing.getAllowedFaces().contains(face) || !facing.hasFace(face)) {
                continue;
            }
            if (sturdy(face, column, y, mantle) || vine && (ceiling || vineAboveCarries(face, column, y, mantle))) {
                side = true;
            } else {
                facing.setFace(face, false);
            }
        }
        if (!side) {
            return false;
        }
        if (facing.getAllowedFaces().contains(BlockFace.UP)) {
            facing.setFace(BlockFace.UP, ceiling);
        }
        if (facing.getAllowedFaces().contains(BlockFace.DOWN) && facing.hasFace(BlockFace.DOWN) && !sturdy(BlockFace.DOWN, column, y, mantle)) {
            facing.setFace(BlockFace.DOWN, false);
        }
        return true;
    }

    private static boolean sturdy(BlockFace face, DecorationColumn column, int y, EngineMantle mantle) {
        int neighbourY = y + face.getModY();
        BlockFace attached = face.getOppositeFace();
        if (mantle != null && sturdy(mantle.getMantle().get(column.worldX() + face.getModX(), neighbourY,
                column.worldZ() + face.getModZ(), NativeBlockState.class), attached)) {
            return true;
        }
        int neighbourX = column.localX() + face.getModX();
        int neighbourZ = column.localZ() + face.getModZ();
        return neighbourX >= 0 && neighbourX <= 15 && neighbourZ >= 0 && neighbourZ <= 15 && neighbourY >= 0 && neighbourY < column.height()
                && sturdy(column.output().get(neighbourX, neighbourY, neighbourZ), attached);
    }

    private static boolean sturdy(NativeBlockState state, BlockFace attached) {
        return state != null && ((BlockData) state.nativeHandle()).isFaceSturdy(attached, BlockSupport.FULL);
    }

    private static boolean vineAboveCarries(BlockFace face, DecorationColumn column, int y, EngineMantle mantle) {
        if (mantle != null && carries(mantle.getMantle().get(column.worldX(), y + 1, column.worldZ(),
                NativeBlockState.class), face)) {
            return true;
        }
        return y + 1 < column.height() && carries(column.get(y + 1), face);
    }

    private static boolean carries(NativeBlockState state, BlockFace face) {
        return state != null && state.nativeHandle() instanceof MultipleFacing facing
                && VINE.equals(IrisProceduralBlocks.materialKey(state)) && facing.hasFace(face);
    }

    @Override
    public boolean canGoOn(NativeBlockState surface, boolean upward) {
        return ((BlockData) surface.nativeHandle()).isFaceSturdy(upward ? BlockFace.UP : BlockFace.DOWN, BlockSupport.FULL);
    }
}
