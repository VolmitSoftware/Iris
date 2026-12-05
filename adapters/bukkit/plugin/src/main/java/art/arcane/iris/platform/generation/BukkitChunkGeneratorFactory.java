package art.arcane.iris.platform.generation;

import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.task.RegionScheduler;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * The only way to get a Bukkit chunk generator outside its own package. Every generator it returns already watches its
 * pack and listens for its world's init event, which attaches the engine, so none reaches Bukkit unstarted.
 */
public final class BukkitChunkGeneratorFactory implements BukkitWorldGenerator.Factory {
    private final VolmitPlugin plugin;
    private final RegionScheduler scheduler;

    public BukkitChunkGeneratorFactory(VolmitPlugin plugin, RegionScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
    }

    @Override
    public BukkitChunkGenerator create(IrisWorld world, boolean studio, File packRoot, String dimensionKey,
                                       @Nullable GenerationHistory generationHistory) {
        return new BukkitChunkGenerator(world, studio, packRoot, dimensionKey, generationHistory, scheduler).start(plugin);
    }
}
