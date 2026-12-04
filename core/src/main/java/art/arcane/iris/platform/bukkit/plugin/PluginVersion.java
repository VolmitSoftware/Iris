package art.arcane.iris.platform.bukkit.plugin;

import org.bukkit.plugin.Plugin;

public final class PluginVersion {
    private PluginVersion() {
    }

    // Paper deprecates the plugin description, but Spigot has no other source for the version.
    @SuppressWarnings("deprecation")
    public static String of(Plugin plugin) {
        return plugin.getDescription().getVersion();
    }
}
