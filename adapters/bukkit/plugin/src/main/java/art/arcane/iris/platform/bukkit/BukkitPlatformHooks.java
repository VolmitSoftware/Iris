package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.block.BlockDataMergeSupport;
import art.arcane.iris.generation.block.BukkitTiles;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.DecoratorPlatformHooks;

/**
 * Binds the Bukkit side of the block rules core generation asks the platform for.
 */
public final class BukkitPlatformHooks {
    private BukkitPlatformHooks() {
    }

    public static void bind() {
        BukkitDecoratorHooks decorators = new BukkitDecoratorHooks();
        DecoratorPlatformHooks.bind(decorators, decorators);
        BlockDataMergeSupport.bindPlatformMerger(new BukkitStateMerger(BukkitBlockResolution::get));
        TileData.bindPlatformReader(BukkitTiles::read);
        TileData.bindPlatformFactory(BukkitTiles::of);
    }
}
