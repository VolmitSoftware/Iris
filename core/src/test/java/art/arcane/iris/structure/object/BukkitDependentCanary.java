package art.arcane.iris.structure.object;

import org.bukkit.block.BlockFace;

/**
 * Negative control for the pack type purity gate: initializing it reads a Bukkit constant.
 */
final class BukkitDependentCanary {
    static final BlockFace FACE = BlockFace.NORTH;

    private BukkitDependentCanary() {
    }
}
