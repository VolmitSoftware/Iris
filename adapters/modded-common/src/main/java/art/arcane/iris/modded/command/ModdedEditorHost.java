package art.arcane.iris.modded.command;

import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.studio.editor.IrisEditor;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.util.editor.service.EditorHost;
import art.arcane.volmlib.util.editor.service.EditorServerName;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** {@link EditorHost} on Fabric, Forge and NeoForge, where operator levels stand for the permission nodes. */
record ModdedEditorHost(NativeModdedServer server, NativeModdedLoader loader) implements EditorHost {
    private static final int GAMEMASTER = 2;
    private static final int OWNER = 4;

    @Override
    public String platform() {
        return loader.platformName().toLowerCase(Locale.ROOT);
    }

    @Override
    public String minecraftVersion() {
        return loader.minecraftVersion();
    }

    @Override
    public String version() {
        return loader.modVersion();
    }

    @Override
    public String serverName() {
        return EditorServerName.fallback(server.motd(), server.folder());
    }

    @Override
    public String playerName(UUID player) {
        return server.playerName(player).orElseGet(() -> player.toString().substring(0, 8));
    }

    @Override
    public void log(String line) {
        ModdedIrisLog.info(line);
    }

    @Override
    public void warn(String line) {
        ModdedIrisLog.warn(line);
    }

    @Override
    public void permission(UUID player, String node, Consumer<Admin> result) {
        server.execute(() -> result.accept(server.operatorLevel(player) >= level(node) ? Admin.ADMIN : Admin.NOT_ADMIN));
    }

    @Override
    public String grantedBy(String node) {
        return "operator level " + level(node);
    }

    private static int level(String node) {
        return node.equals(IrisEditor.COMMANDS) ? OWNER : GAMEMASTER;
    }

    @Override
    public void notice(Optional<UUID> player, String line) {
        server.execute(() -> server.forEachPlayer((NativeProtocolPlayer online) -> {
            if (online.isGameMaster() || player.isPresent() && player.get().equals(online.id())) {
                online.sendMessage("Iris: " + line);
            }
        }));
    }
}
