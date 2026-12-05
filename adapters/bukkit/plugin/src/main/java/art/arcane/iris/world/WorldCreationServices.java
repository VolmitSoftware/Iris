package art.arcane.iris.world;

import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;

import java.util.Objects;

/**
 * What creating an Iris world hands work to: the datapacks the world needs, the Multiverse registration, the
 * runtime control that moves the creator in, the queue that deletes a failed world's files at the next start and
 * the factory that creates the world's chunk generator.
 */
public record WorldCreationServices(DatapackServices datapacks, MultiverseCoreLink multiverse,
                                    WorldRuntimeControlAccess runtimeControl, WorldDeletionQueue deletions,
                                    BukkitWorldGenerator.Factory generators) {
    public WorldCreationServices {
        Objects.requireNonNull(datapacks, "datapacks");
        Objects.requireNonNull(multiverse, "multiverse");
        Objects.requireNonNull(runtimeControl, "runtimeControl");
        Objects.requireNonNull(deletions, "deletions");
        Objects.requireNonNull(generators, "generators");
    }
}
