package art.arcane.iris.platform.bukkit;

import art.arcane.iris.platform.generation.ChunkGenerationHost;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.history.GenerationHistory;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * The Iris chunk generator a Bukkit world runs on, as the plugin's world tools see it. Core's native generation
 * policies read the same generator through {@link ChunkGenerationHost}.
 */
public interface BukkitWorldGenerator extends PlatformChunkGenerator, ChunkGenerationHost {
    boolean isStudioEntryBootstrapActive();

    void endStudioEntryBootstrap();

    boolean isAuthoringStudio();

    void touch(World world);

    Location getInitialSpawnLocation(World world);

    @FunctionalInterface
    interface Factory {
        ChunkGenerator create(IrisWorld world, boolean studio, File packRoot, String dimensionKey,
                              @Nullable GenerationHistory generationHistory);
    }
}
