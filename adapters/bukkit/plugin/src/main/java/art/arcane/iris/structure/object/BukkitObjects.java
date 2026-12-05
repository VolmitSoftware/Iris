package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.util.math.Vector3i;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

/**
 * Copies Iris objects between their voxel volume and a live Bukkit world: capturing placed blocks into an object and
 * pasting an object's blocks and tiles straight into the world, outside world generation.
 */
public final class BukkitObjects {
    private static final String CLEARED_BLOCK = "CAVE_AIR";

    private BukkitObjects() {
    }

    public static void capture(IrisObject object, int x, int y, int z, Block block, boolean legacy) {
        if (block == null) {
            object.setUnsigned(x, y, z, null);
            return;
        }

        BlockData data = block.getBlockData();
        ExternalDataService externalData = IrisServices.getOrNull(ExternalDataService.class);
        if (externalData != null) {
            data = externalData.captureBlockData(data);
        }
        object.setUnsigned(x, y, z, BukkitBlockState.of(data));
        TileData state = BukkitTiles.capture(block, legacy);
        if (state != null) {
            IrisLogging.debug("Saved State " + object.getSigned(x, y, z));
            object.setUnsignedTile(x, y, z, state);
        }
    }

    public static void paste(IrisObject object, Location at) {
        Location origin = at.clone().add(0, object.getCenter().getY(), 0);
        object.forEachBlock((offset, state, tile) -> {
            Block block = blockAt(origin, offset);
            placeBlock(block, (BlockData) state.nativeHandle());
            if (tile != null) {
                IrisLogging.info(tile.toString());
                BukkitTiles.tryApply(tile, block);
            }
        });
    }

    public static void pasteCentered(IrisObject object, Location at) {
        Location origin = centered(object, at);
        object.forEachBlock((offset, state, tile) -> {
            Block block = blockAt(origin, offset);
            placeBlock(block, (BlockData) state.nativeHandle());
            if (tile != null) {
                BukkitTiles.tryApply(tile, block);
            }
        });
    }

    public static void clearCentered(IrisObject object, Location at) {
        Location origin = centered(object, at);
        BlockData cleared = (BlockData) BlockStates.getState(CLEARED_BLOCK).nativeHandle();
        object.forEachBlock((offset, state, tile) -> blockAt(origin, offset).setBlockData(cleared, false));
    }

    private static Location centered(IrisObject object, Location at) {
        Vector3i center = object.getCenter();
        return at.clone().add(center.getX(), center.getY(), center.getZ());
    }

    private static Block blockAt(Location origin, IrisBlockVector offset) {
        return origin.clone().add(offset.getX(), offset.getY(), offset.getZ()).getBlock();
    }

    private static void placeBlock(Block block, BlockData data) {
        if (data instanceof IrisCustomData custom) {
            ExternalDataService external = IrisServices.getOrNull(ExternalDataService.class);
            if (external != null && external.placeBlock(block, custom.getCustom())) {
                return;
            }
            block.setBlockData(custom.getBase(), false);
            IrisLogging.warnOnce("object-paste:external:" + custom.getCustom(),
                    "Direct placement of %s is unavailable; only its base block was placed.", custom.getCustom());
            return;
        }
        block.setBlockData(data, false);
    }
}
