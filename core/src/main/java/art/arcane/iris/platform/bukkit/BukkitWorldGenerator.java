package art.arcane.iris.platform.bukkit;

import art.arcane.iris.platform.generation.GenerationStagePermit;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.history.GenerationHistory;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * The Iris chunk generator a Bukkit world runs on, as core's Bukkit bindings and world tools see it. The Bukkit plugin
 * implements it and hosts the {@link Factory} that creates it.
 */
public interface BukkitWorldGenerator extends PlatformChunkGenerator {
    GenerationStagePermit acquireGenerationStage(String operation);

    @Nullable
    GenerationHistory getGenerationHistory();

    boolean shouldGenerateStructures();

    boolean isStudioEntryBootstrapActive();

    void endStudioEntryBootstrap();

    boolean isAuthoringStudio();

    boolean isJigsawStudioActive();

    boolean usesFlatStudioTerrain();

    int getAuthoringFloorY();

    int getAuthoringBaseHeight();

    void touch(World world);

    Location getInitialSpawnLocation(World world);

    @FunctionalInterface
    interface Factory {
        ChunkGenerator create(IrisWorld world, boolean studio, File packRoot, String dimensionKey,
                              @Nullable GenerationHistory generationHistory);
    }
}
