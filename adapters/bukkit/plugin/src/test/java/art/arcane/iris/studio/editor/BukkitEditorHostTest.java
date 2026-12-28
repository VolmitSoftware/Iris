package art.arcane.iris.studio.editor;

import art.arcane.iris.Iris;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.util.editor.service.EditorHost;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.cacheddata.CachedPermissionData;
import net.luckperms.api.model.user.User;
import net.luckperms.api.util.Tristate;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class BukkitEditorHostTest {
    private static final UUID COOPER = UUID.fromString("0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10");
    private final BukkitEditorHost host = new BukkitEditorHost();
    private final OfflinePlayer offline = mock(OfflinePlayer.class);
    private final PluginManager plugins = mock(PluginManager.class);
    private final ServicesManager services = mock(ServicesManager.class);
    // Everything that needs no server; the offline check runs on a thread of its own, where static mocks do not reach.
    private MockedStatic<Bukkit> bukkit;
    private MockedStatic<J> scheduler;
    private MockedStatic<Iris> iris;

    @Before
    public void prepare() {
        bukkit = mockStatic(Bukkit.class);
        scheduler = mockStatic(J.class);
        iris = mockStatic(Iris.class);
        bukkit.when(() -> Bukkit.getOfflinePlayer(COOPER)).thenReturn(offline);
        bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
        bukkit.when(Bukkit::getServicesManager).thenReturn(services);
    }

    @After
    public void release() {
        iris.close();
        scheduler.close();
        bukkit.close();
    }

    @Test
    public void namesTheSoftwareAsStudioKnowsIt() {
        for (List<String> names : List.of(List.of("Paper", "paper"), List.of("Purpur", "purpur"), List.of("Folia", "folia"), List.of("CraftBukkit", "spigot"), List.of("Leaf", "other"))) {
            bukkit.when(Bukkit::getName).thenReturn(names.getFirst());
            assertEquals(names.getLast(), host.platform());
        }
        Server server = mock(Server.class);
        bukkit.when(Bukkit::getServer).thenReturn(server);
        bukkit.when(Bukkit::getBukkitVersion).thenReturn("0.0-R0.1-SNAPSHOT");
        when(server.getBukkitVersion()).thenReturn("0.0-R0.1-SNAPSHOT");
        when(server.getVersion()).thenReturn("26.3-278-main@13dbc12 (MC: 26.3)");
        assertEquals("Paper names 0.0 as its Bukkit version", "26.3", host.minecraftVersion());
        bukkit.when(Bukkit::getMotd).thenReturn("§aTwin Peaks\nsecond line");
        assertEquals("Twin Peaks", host.serverName());
        assertEquals("0f6c1f0e", host.playerName(COOPER));
        when(offline.getName()).thenReturn("Cooper");
        assertEquals("Cooper", host.playerName(COOPER));
    }

    @Test
    public void somebodyOnlineIsAskedOnTheirOwnThread() throws Exception {
        Player online = mock(Player.class);
        bukkit.when(() -> Bukkit.getPlayer(COOPER)).thenReturn(online);
        scheduler.when(() -> J.runEntity(eq(online), any(Runnable.class))).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return true;
        });
        assertEquals(EditorHost.Admin.NOT_ADMIN, asked());
        when(online.hasPermission(IrisEditor.PAIR)).thenReturn(true);
        assertEquals(EditorHost.Admin.ADMIN, asked());
        scheduler.when(() -> J.runEntity(eq(online), any(Runnable.class))).thenReturn(false);
        assertEquals("a player who is just leaving", EditorHost.Admin.UNKNOWN, asked());
    }

    private EditorHost.Admin asked() throws Exception {
        CompletableFuture<EditorHost.Admin> answer = new CompletableFuture<>();
        host.permission(COOPER, IrisEditor.PAIR, answer::complete);
        return answer.get(10, TimeUnit.SECONDS);
    }

    @Test
    public void somebodyOfflineCountsAsOperatorOrByVault() {
        assertEquals(EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        when(plugins.isPluginEnabled("LuckPerms")).thenReturn(true);
        assertEquals("LuckPerms may know more than the server", EditorHost.Admin.UNKNOWN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));

        Permission vault = mock(Permission.class);
        when(vault.isEnabled()).thenReturn(true);
        when(services.getKnownServices()).thenReturn(Set.of(Permission.class));
        when(services.getRegistration(Permission.class)).thenReturn(new RegisteredServiceProvider<>(Permission.class, vault, null, null));
        assertEquals(EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        when(vault.playerHas(null, offline, IrisEditor.PAIR)).thenReturn(true);
        assertEquals(EditorHost.Admin.ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        assertEquals(EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.COMMANDS));

        when(vault.playerHas(null, offline, IrisEditor.PAIR)).thenReturn(false);
        when(vault.playerHas(null, offline, "iris.all")).thenReturn(true);
        assertEquals("iris.all brings iris.editor.pair", EditorHost.Admin.ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        assertEquals("but no commands", EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.COMMANDS));
        when(vault.playerHas(null, offline, "iris.editor")).thenReturn(true);
        assertEquals(EditorHost.Admin.ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.COMMANDS));

        when(vault.playerHas(null, offline, "iris.editor")).thenReturn(false);
        when(offline.isOp()).thenReturn(true);
        assertEquals(EditorHost.Admin.ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.COMMANDS));
    }

    @Test
    public void aNoOfLuckPermsWinsOverTheOperatorListAndTheParents() {
        Map<String, Tristate> nodes = new HashMap<>();
        LuckPerms luckPerms = mock(LuckPerms.class, RETURNS_DEEP_STUBS);
        User user = mock(User.class, RETURNS_DEEP_STUBS);
        when(offline.getUniqueId()).thenReturn(COOPER);
        when(luckPerms.getUserManager().loadUser(COOPER)).thenReturn(CompletableFuture.completedFuture(user));
        CachedPermissionData permissions = user.getCachedData().getPermissionData();
        when(permissions.checkPermission(anyString())).thenAnswer(call -> nodes.getOrDefault(call.<String>getArgument(0), Tristate.UNDEFINED));
        when(plugins.isPluginEnabled("LuckPerms")).thenReturn(true);
        when(services.getKnownServices()).thenReturn(Set.of(LuckPerms.class));
        when(services.getRegistration(LuckPerms.class)).thenReturn(new RegisteredServiceProvider<>(LuckPerms.class, luckPerms, null, null));

        assertEquals(EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        nodes.put("iris.all", Tristate.TRUE);
        assertEquals(EditorHost.Admin.ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        nodes.put(IrisEditor.PAIR, Tristate.FALSE);
        assertEquals(EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        when(offline.isOp()).thenReturn(true);
        assertEquals(EditorHost.Admin.NOT_ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
        nodes.clear();
        assertEquals("nothing set leaves the operator list", EditorHost.Admin.ADMIN, BukkitEditorHost.offline(COOPER, IrisEditor.PAIR));
    }

    @Test
    public void offlineCountsTheSameParentsAsThePluginFile() throws Exception {
        YamlConfiguration plugin = new YamlConfiguration();
        plugin.options().pathSeparator('/');
        try (Reader file = new InputStreamReader(getClass().getResourceAsStream("/plugin.yml"), StandardCharsets.UTF_8)) {
            plugin.load(file);
        }
        ConfigurationSection permissions = plugin.getConfigurationSection("permissions");
        for (String node : List.of(IrisEditor.PAIR, IrisEditor.COMMANDS)) {
            Set<String> parents = permissions.getKeys(false).stream().filter(name -> permissions.getBoolean(name + "/children/" + node)).collect(Collectors.toSet());
            assertEquals(node, parents, Set.copyOf(BukkitEditorHost.BROUGHT_BY.get(node)));
        }
    }
}
