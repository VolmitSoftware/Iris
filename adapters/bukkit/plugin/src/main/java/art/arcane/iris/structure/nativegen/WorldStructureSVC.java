package art.arcane.iris.structure.nativegen;

import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.platform.generation.BukkitChunkGenerator;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.IrisToolbelt;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/** Prepares a world's native structures: the frequencies its dimension sets, and the entry of a Studio world. */
public final class WorldStructureSVC implements IrisService {
    @Override
    public void onEnable() {
        for (World world : Bukkit.getWorlds()) {
            try {
                IrisImportedStructureControl importedStructures = importedStructures(world);
                if (importedStructures != null && importedStructures.hasFrequencyOverrides()) {
                    prepare(world, importedStructures);
                }
            } catch (Throwable e) {
                // One world's failure must not abort the service, and with it the bootstrap.
                IrisLogging.error("Could not prepare the native structures of world '" + world.getName() + "'.");
                IrisLogging.reportError(e);
            }
        }
    }

    @Override
    public void onDisable() {
        for (World world : Bukkit.getWorlds()) {
            INMS.get().abandonStudioStructureBootstrap(world);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWorldInit(WorldInitEvent event) {
        World world = event.getWorld();
        boolean studioEntry = world.getGenerator() instanceof BukkitChunkGenerator generator
                && generator.isStudioEntryBootstrapActive();
        IrisImportedStructureControl importedStructures = importedStructures(world);
        if (studioEntry || importedStructures != null && importedStructures.hasFrequencyOverrides()) {
            prepare(world, importedStructures == null ? new IrisImportedStructureControl() : importedStructures);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldUnload(WorldUnloadEvent event) {
        INMS.get().abandonStudioStructureBootstrap(event.getWorld());
    }

    private static void prepare(World world, IrisImportedStructureControl importedStructures) {
        try {
            INMS.get().prepareStructures(world, importedStructures);
        } catch (Throwable error) {
            throw new IllegalStateException(
                    "Could not prepare the native structures of world '" + world.getName() + "'", error);
        }
    }

    private static IrisImportedStructureControl importedStructures(World world) {
        PlatformChunkGenerator generator = IrisToolbelt.access(world);
        if (generator == null || generator.getTarget() == null
                || generator.getTarget().getDimension() == null) {
            return null;
        }
        return generator.getTarget().getDimension().getImportedStructures();
    }
}
