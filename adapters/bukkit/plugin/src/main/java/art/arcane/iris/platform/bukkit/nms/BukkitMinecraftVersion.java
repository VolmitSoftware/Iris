package art.arcane.iris.platform.bukkit.nms;

import org.bukkit.Server;

import java.lang.reflect.Method;

/** Reads the Minecraft version a Bukkit server runs from what the server reports about itself. */
public final class BukkitMinecraftVersion {
    private BukkitMinecraftVersion() {
    }

    public static MinecraftVersion detect(Server server) {
        if (server == null) {
            return null;
        }

        MinecraftVersion runtimeVersion = fromRuntimeMinecraftVersion(server);
        if (runtimeVersion != null) {
            return runtimeVersion;
        }

        MinecraftVersion decoratedVersion = MinecraftVersion.fromDecoratedVersion(server.getVersion());
        if (decoratedVersion != null) {
            return decoratedVersion;
        }

        return MinecraftVersion.fromBukkitVersion(server.getBukkitVersion());
    }

    private static MinecraftVersion fromRuntimeMinecraftVersion(Server server) {
        try {
            Method method = server.getClass().getMethod("getMinecraftVersion");
            Object value = method.invoke(server);
            if (value instanceof String version) {
                return MinecraftVersion.fromVersionToken(version);
            }
        } catch (ReflectiveOperationException ignored) {
            return null;
        }

        return null;
    }
}
