package art.arcane.iris;

import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.pack.datapack.DatapackIngestService.StartupValidationOutcome;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.BukkitWorldReconciler;
import art.arcane.iris.world.IrisWorldGeneratorResolver;
import art.arcane.iris.world.PendingWorldDeleteQueue;
import art.arcane.iris.world.PendingWorldReplacementManager;
import art.arcane.iris.world.task.RegionScheduler;
import org.bukkit.Bukkit;

/**
 * The startup work on worlds and packs: the refusal of worlds Iris cannot serve yet, the datapack install and
 * validation, the replacement and deletion journals and the reconciliation of the worlds the server loaded.
 */
final class StartupWorlds {
    private final RegionScheduler scheduler;
    private final DatapackServices datapacks;
    private final IrisWorldGeneratorResolver generatorResolver;
    private final BukkitWorldReconciler worldReconciler;
    private final PendingWorldReplacementManager pendingWorldReplacements;
    private final PendingWorldDeleteQueue pendingWorldDeletes;

    StartupWorlds(RegionScheduler scheduler, DatapackServices datapacks, IrisWorldGeneratorResolver generatorResolver,
                  BukkitWorldReconciler worldReconciler, PendingWorldReplacementManager pendingWorldReplacements,
                  PendingWorldDeleteQueue pendingWorldDeletes) {
        this.scheduler = scheduler;
        this.datapacks = datapacks;
        this.generatorResolver = generatorResolver;
        this.worldReconciler = worldReconciler;
        this.pendingWorldReplacements = pendingWorldReplacements;
        this.pendingWorldDeletes = pendingWorldDeletes;
    }

    void refuseUnservedWorlds(Iris plugin) {
        generatorResolver.refusals().attach(plugin);
    }

    boolean startupWorldsCreated() {
        return generatorResolver.refusals().startupWorldsCreated();
    }

    void listenForReplacements(Iris plugin) {
        Bukkit.getPluginManager().registerEvents(pendingWorldReplacements, plugin);
        pendingWorldReplacements.registerPlatformEntryListener();
    }

    void installDatapacks() {
        datapacks.installer().installAtStartup();
    }

    StartupValidationOutcome validateDatapacks() {
        return datapacks.ingest().validateOnStartup();
    }

    void validatePacks(ExternalDataService externalData) {
        externalData.setContentChangeListener(generatorResolver::requestExternalContentRefresh);
        generatorResolver.validateAllPacks();
    }

    void processPendingJournals() {
        pendingWorldReplacements.processPendingStartupReplacements();
        pendingWorldDeletes.processPendingStartupWorldDeletes();
    }

    void verifyPublishedWorlds() {
        pendingWorldReplacements.captureVanillaLevelContext();
        pendingWorldReplacements.verifyLoadedPublishedWorlds();
    }

    void runPostStartupDatapackTasks() {
        datapacks.ingest().runPostStartupTasks();
    }

    void reconcile() {
        generatorResolver.startupWorldsReady().whenComplete((ignored, failure) -> {
            if (failure != null) {
                IrisLogging.reportError("Could not resume Iris startup world reconciliation.", failure);
                return;
            }
            scheduler.runOnServerThread(() -> worldReconciler.checkForBukkitWorlds(s -> true));
        });
    }
}
