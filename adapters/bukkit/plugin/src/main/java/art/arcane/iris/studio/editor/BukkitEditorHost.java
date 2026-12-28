package art.arcane.iris.studio.editor;

import art.arcane.iris.Iris;
import art.arcane.iris.platform.bukkit.nms.MinecraftVersion;
import art.arcane.iris.platform.bukkit.plugin.EditorChat;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.editor.service.EditorHost;
import art.arcane.volmlib.util.editor.service.EditorServerName;
import art.arcane.volmlib.util.editor.service.LuckPermsLookup;
import art.arcane.volmlib.util.editor.service.OfflinePermission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** {@link EditorHost} on Paper, Spigot and Folia. */
final class BukkitEditorHost implements EditorHost {
    private static final String VAULT_PERMISSIONS = "net.milkbowl.vault.permission.Permission";
    /** Permission plugins that can grant nodes to offline players without Vault. */
    private static final List<String> PERMISSION_PLUGINS = List.of("LuckPerms", "PermissionsEx", "GroupManager",
            "UltraPermissions", "PowerRanks", "bPermissions", "zPermissions");
    /** The nodes in plugin.yml that bring another one along. */
    static final Map<String, List<String>> BROUGHT_BY = Map.of(
            IrisEditor.PAIR, List.of("iris.editor", "iris.all"), IrisEditor.COMMANDS, List.of("iris.editor"));

    @Override
    public String platform() {
        String name = Bukkit.getName().toLowerCase(Locale.ROOT);
        return switch (name) {
            case "paper", "purpur", "folia", "spigot" -> name;
            case "craftbukkit" -> "spigot";
            default -> "other";
        };
    }

    @Override
    public String minecraftVersion() {
        MinecraftVersion detected = MinecraftVersion.detect(Bukkit.getServer());
        return detected == null ? "" : detected.value();
    }

    @Override
    public String version() {
        return Iris.instance.getDescription().getVersion();
    }

    @Override
    public String serverName() {
        return EditorServerName.fallback(Bukkit.getMotd(), Path.of("").toAbsolutePath());
    }

    @Override
    public String playerName(UUID player) {
        String name = Bukkit.getOfflinePlayer(player).getName();
        return name == null || name.isBlank() ? player.toString().substring(0, 8) : name;
    }

    @Override
    public void log(String line) {
        Iris.info("%s", line);
    }

    @Override
    public void warn(String line) {
        Iris.warn("%s", line);
    }

    @Override
    public void permission(UUID player, String node, Consumer<Admin> result) {
        Player online = Bukkit.getPlayer(player);
        if (online == null) {
            // A permission plugin may load the player from disk, so this never runs on the server thread.
            Thread.ofVirtual().name("Iris-editor-permission").start(() -> result.accept(offline(player, node)));
        } else if (!J.runEntity(online, () -> result.accept(online.hasPermission(node) ? Admin.ADMIN : Admin.NOT_ADMIN))) {
            result.accept(Admin.UNKNOWN);
        }
    }

    static Admin offline(UUID player, String node) {
        OfflinePlayer offline = Bukkit.getOfflinePlayer(player);
        PluginManager plugins = Bukkit.getPluginManager();
        return OfflinePermission.held(node, BROUGHT_BY.getOrDefault(node, List.of()), asked -> byDefault(plugins, offline, asked),
                asked -> plugin(offline, asked), PERMISSION_PLUGINS.stream().anyMatch(plugins::isPluginEnabled));
    }

    private static boolean byDefault(PluginManager plugins, OfflinePlayer offline, String node) {
        Permission declared = plugins.getPermission(node);
        return (declared == null ? PermissionDefault.OP : declared.getDefault()).getValue(offline.isOp());
    }

    /** LuckPerms first: Vault cannot tell its no from a node nobody set. */
    private static Optional<OfflinePermission.Answer> plugin(OfflinePlayer player, String node) {
        return ask(LuckPermsLookup.SERVICE, (service, luckPerms) -> LuckPermsLookup.ask(service, luckPerms, player.getUniqueId(), node))
                .or(() -> ask(VAULT_PERMISSIONS, (service, vault) -> vault(service, vault, player, node)));
    }

    // Paper hides the classes of other plugins, but the registered service brings its own.
    private static Optional<OfflinePermission.Answer> ask(String name, BiFunction<Class<?>, Object, Optional<OfflinePermission.Answer>> question) {
        for (Class<?> service : Bukkit.getServicesManager().getKnownServices()) {
            RegisteredServiceProvider<?> registered = service.getName().equals(name) ? Bukkit.getServicesManager().getRegistration(service) : null;
            if (registered != null) {
                return question.apply(service, registered.getProvider());
            }
        }
        return Optional.empty();
    }

    private static Optional<OfflinePermission.Answer> vault(Class<?> service, Object vault, OfflinePlayer player, String node) {
        try {
            if (!(Boolean) service.getMethod("isEnabled").invoke(vault)) {
                return Optional.empty();
            }
            boolean held = (Boolean) service.getMethod("playerHas", String.class, OfflinePlayer.class, String.class).invoke(vault, null, player, node);
            return Optional.of(held ? OfflinePermission.Answer.GRANTED : OfflinePermission.Answer.UNSET);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            Iris.debug("Vault cannot tell the permission " + node + " of " + player + ": " + unavailable);
            return Optional.empty();
        }
    }

    @Override
    public void notice(Optional<UUID> player, String line) {
        J.s(() -> {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.hasPermission(IrisEditor.NOTIFY) || player.isPresent() && player.get().equals(online.getUniqueId())) {
                    EditorChat.notice(new VolmitSender(online), line);
                }
            }
        });
    }
}
