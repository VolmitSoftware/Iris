package art.arcane.iris.platform.bukkit;

import art.arcane.iris.diagnostics.splash.IrisSplashComposer;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.world.safeguard.Mode;
import org.bukkit.Bukkit;

import java.util.List;

public final class BukkitIrisSplash {
    private static final String MINECRAFT_VERSION_MARKER = " (MC:";

    private BukkitIrisSplash() {
    }

    public static String compose(Mode mode, List<List<IrisSplashComposer.Detail>> detailRows) {
        String irisVersion = VolmitPlugin.versionOf(BukkitPlatform.plugin());
        return mode.composeSplash(irisVersion, serverVersion(), detailRows);
    }

    private static String serverVersion() {
        String version = Bukkit.getVersion();
        int marker = version.indexOf(MINECRAFT_VERSION_MARKER);
        if (marker == -1) {
            return version;
        }
        return version.substring(0, marker);
    }
}
