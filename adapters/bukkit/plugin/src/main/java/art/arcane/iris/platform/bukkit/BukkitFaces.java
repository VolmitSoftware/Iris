package art.arcane.iris.platform.bukkit;

import art.arcane.iris.pack.value.IrisDirection;
import org.bukkit.block.BlockFace;

/**
 * Maps Bukkit block faces onto the axis-aligned directions Iris authors with.
 */
public final class BukkitFaces {
    private BukkitFaces() {
    }

    public static IrisDirection direction(BlockFace f) {
        return switch (f) {
            case DOWN -> IrisDirection.DOWN_NEGATIVE_Y;
            case EAST, EAST_NORTH_EAST, EAST_SOUTH_EAST -> IrisDirection.EAST_POSITIVE_X;
            case NORTH, NORTH_NORTH_WEST, NORTH_EAST, NORTH_NORTH_EAST, NORTH_WEST -> IrisDirection.NORTH_NEGATIVE_Z;
            case SELF, UP -> IrisDirection.UP_POSITIVE_Y;
            case SOUTH, SOUTH_EAST, SOUTH_SOUTH_EAST, SOUTH_SOUTH_WEST, SOUTH_WEST -> IrisDirection.SOUTH_POSITIVE_Z;
            case WEST, WEST_NORTH_WEST, WEST_SOUTH_WEST -> IrisDirection.WEST_NEGATIVE_X;
        };
    }
}
