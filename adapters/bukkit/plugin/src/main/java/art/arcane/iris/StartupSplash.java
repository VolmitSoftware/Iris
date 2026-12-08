package art.arcane.iris;

import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import java.util.function.Supplier;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.diagnostics.splash.IrisSplashComposer;
import art.arcane.iris.diagnostics.splash.IrisSplashPackScanner;
import art.arcane.iris.pack.DefaultPackBootstrapProvisioner;
import art.arcane.iris.generation.simd.SimdSupport;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.LegacyMarkup;
import art.arcane.iris.platform.bukkit.BukkitIrisSplash;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.safeguard.IrisSafeguard;
import art.arcane.volmlib.util.plugin.ComponentLog;
import java.io.File;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Prints the startup banner: the logo or plain rows with the pack, biome and runtime facts, then any pack updates.
 */
final class StartupSplash {
    private final Iris plugin;
    private final Supplier<IrisSettings> settings;
    private final Supplier<INMSBinding> nativeBinding;

    StartupSplash(Iris plugin, Supplier<IrisSettings> settings, Supplier<INMSBinding> nativeBinding) {
        this.plugin = plugin;
        this.settings = settings;
        this.nativeBinding = nativeBinding;
    }

    void print(File packFolder) {
        List<IrisSplashPackScanner.SplashPackMetadata> packs = IrisSplashPackScanner.collect(packFolder, IrisLogging::reportError);
        List<List<IrisSplashComposer.Detail>> startupFacts = startupFacts(packs);
        if (settings.get().getGeneral().isSplashLogoStartup()) {
            printWithoutLogPrefix(BukkitIrisSplash.compose(IrisSafeguard.mode(), startupFacts));
        } else {
            startupFacts.forEach(row -> Iris.info(IrisSplashComposer.plainRow(row)));
        }
        announcePackUpdates(packs);
    }

    private void printWithoutLogPrefix(String text) {
        if (IrisConsole.shadesConsole()) {
            ComponentLog.logMarkup(plugin, Logger.getLogger("Iris"), "", Level.INFO, LegacyMarkup.mini(LegacyChatColor.escapeTags(text)), null);
            return;
        }
        ComponentLog.logLegacy(plugin, Logger.getLogger("Iris"), "", Level.INFO, text, null);
    }

    private List<List<IrisSplashComposer.Detail>> startupFacts(List<IrisSplashPackScanner.SplashPackMetadata> packs) {
        boolean eagerInjection = settings.get().getGeneral().isEagerRuntimeInjection();
        boolean datapackFromBootstrap = DefaultPackBootstrapProvisioner.wasProvisionedThisStartup();
        return List.of(
                List.of(IrisSplashComposer.Detail.headline("Packs", IrisSplashComposer.packSummary(packs))),
                List.of(new IrisSplashComposer.Detail("Custom biomes", String.valueOf(nativeBinding.get().countCustomBiomes()))),
                List.of(new IrisSplashComposer.Detail("SIMD", SimdSupport.shortStatus()),
                        new IrisSplashComposer.Detail("Datapack", datapackFromBootstrap ? "bootstrap" : "startup install"),
                        new IrisSplashComposer.Detail("Injection", eagerInjection ? "eager" : "deferred")));
    }

    private void announcePackUpdates(List<IrisSplashPackScanner.SplashPackMetadata> packs) {
        IrisSplashComposer.composeUpdateLines(packs).thenAccept(lines -> {
            if (plugin.isEnabled()) {
                lines.forEach(Iris::info);
            }
        });
    }
}
