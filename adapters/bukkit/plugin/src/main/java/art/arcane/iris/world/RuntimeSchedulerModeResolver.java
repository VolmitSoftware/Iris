package art.arcane.iris.world;

import art.arcane.iris.configuration.IrisRuntimeSchedulerMode;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.volmlib.util.scheduling.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Server;

import java.util.Locale;

/**
 * Picks the scheduler the running server needs, honouring the configured mode where the server allows a choice.
 */
public final class RuntimeSchedulerModeResolver {
    private static final String FOLIA_BRAND = "folia";

    private RuntimeSchedulerModeResolver() {
    }

    public static IrisRuntimeSchedulerMode resolve(IrisSettings.IrisSettingsPregen pregen) {
        Server server = Bukkit.getServer();
        if (FoliaScheduler.isRegionizedRuntime(server)) {
            return IrisRuntimeSchedulerMode.FOLIA;
        }
        IrisRuntimeSchedulerMode configuredMode = pregen == null ? null : pregen.getRuntimeSchedulerMode();
        if (configuredMode != null && configuredMode != IrisRuntimeSchedulerMode.AUTO) {
            return configuredMode == IrisRuntimeSchedulerMode.FOLIA ? IrisRuntimeSchedulerMode.PAPER_LIKE : configuredMode;
        }
        return detectFromServerIdentity(server);
    }

    /**
     * A server that calls itself Folia gets the Folia scheduler even when the regionized-runtime probe missed it.
     * Every other server, whatever its brand, runs the Paper-like scheduler.
     */
    private static IrisRuntimeSchedulerMode detectFromServerIdentity(Server server) {
        String bukkitName = Bukkit.getName();
        String bukkitVersion = Bukkit.getVersion();
        String serverClassName = server == null ? "" : server.getClass().getName();
        boolean namesFolia = containsIgnoreCase(bukkitName, FOLIA_BRAND)
                || containsIgnoreCase(bukkitVersion, FOLIA_BRAND)
                || containsIgnoreCase(serverClassName, FOLIA_BRAND);
        return namesFolia ? IrisRuntimeSchedulerMode.FOLIA : IrisRuntimeSchedulerMode.PAPER_LIKE;
    }

    private static boolean containsIgnoreCase(String value, String contains) {
        if (value == null || contains == null || contains.isEmpty()) {
            return false;
        }

        return value.toLowerCase(Locale.ROOT).contains(contains.toLowerCase(Locale.ROOT));
    }
}
