/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.studio.bridge;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisLogging;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The open bridges, one per world. Each is announced in a connection file under {@code ~/.iris/studio/bridges}, which
 * a studio app on the same machine lists to connect without a pasted link; the file goes when the bridge closes, and
 * the bridge goes when its world does.
 */
public final class StudioBridges {
    private static final Path CONNECTION_FOLDER = Path.of(System.getProperty("user.home"), ".iris", "studio", "bridges");
    private static final String OWNER_ONLY = "rw-------";
    private static final Map<String, StudioBridge> OPEN = new ConcurrentHashMap<>();
    private static volatile StudioPackSwitch packSwitch;

    private StudioBridges() {
    }

    /**
     * The bridge to {@code worldName}, started when it has none yet. The connection file names the token of the
     * player who opened it last, the one most likely at this machine's studio app.
     *
     * @param engines  the world's engine whenever asked, or null while it has none; taken over by an open bridge
     *                 whose own engines have none running any more
     * @param openerId the player the studio's teleports move, or null for the console
     */
    public static synchronized StudioBridge open(String worldName, Supplier<Engine> engines, UUID openerId) throws IOException {
        StudioBridge bridge = OPEN.get(worldName);
        if (bridge == null) {
            bridge = StudioBridge.start(new StudioWorld(worldName, engines));
            OPEN.put(worldName, bridge);
        } else {
            bridge.useEnginesWhenStale(engines);
        }
        announce(bridge, openerId);
        return bridge;
    }

    public static Optional<StudioBridge> find(String worldName) {
        return Optional.ofNullable(OPEN.get(worldName));
    }

    /** The worlds with an open bridge, by name. */
    public static List<String> worldNames() {
        return OPEN.keySet().stream().sorted().toList();
    }

    /** Lets the studio switch packs through {@code packSwitch}; without one the studio offers no other pack. */
    public static void usePackSwitch(StudioPackSwitch packSwitch) {
        StudioBridges.packSwitch = packSwitch;
    }

    static StudioPackSwitch packSwitch() {
        return packSwitch;
    }

    /** Closes the bridge to a world that unloaded, so it lets go of the world's engine; see {@link StudioBridge#closesWithWorld()}. */
    public static synchronized void worldClosed(String worldName) {
        StudioBridge bridge = OPEN.get(worldName);
        if (bridge != null && bridge.closesWithWorld()) {
            close(worldName);
        }
    }

    public static synchronized void close(String worldName) {
        StudioBridge bridge = OPEN.remove(worldName);
        if (bridge == null) {
            return;
        }
        bridge.close();
        withdraw(bridge);
    }

    public static synchronized void closeAll() {
        StudioWindow.closeAll();
        for (StudioBridge bridge : OPEN.values()) {
            bridge.close();
            withdraw(bridge);
        }
        OPEN.clear();
    }

    /** Tells where the bridge listens without its token, which the connection file and the link alone carry. */
    public static void logWhereToConnect(StudioBridge bridge) {
        IrisLogging.info("Iris Studio for %s listens on port %d; the studio app on this machine lists it under its open worlds",
                bridge.worldName(), bridge.port());
    }

    private static void announce(StudioBridge bridge, UUID openerId) {
        try {
            Files.createDirectories(CONNECTION_FOLDER);
            Path file = connectionFile(bridge);
            Connection connection = new Connection(bridge.worldName(), bridge.port(), bridge.token(openerId), bridge.link(openerId),
                    ProcessHandle.current().pid(), System.currentTimeMillis());
            Files.deleteIfExists(file);
            createReadableByOwnerOnly(file);
            Files.writeString(file, new Gson().toJson(connection), StandardCharsets.UTF_8);
        } catch (IOException error) {
            IrisLogging.warn("Could not write the studio connection file: %s", error.getMessage());
        }
    }

    // The file holds the token, so other users of the machine must not read it, not even before it is written.
    private static void createReadableByOwnerOnly(Path file) throws IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY)));
            return;
        }
        Files.createFile(file);
    }

    private static void withdraw(StudioBridge bridge) {
        try {
            Files.deleteIfExists(connectionFile(bridge));
        } catch (IOException error) {
            IrisLogging.debug("Could not remove the studio connection file: " + error.getMessage());
        }
    }

    private static Path connectionFile(StudioBridge bridge) {
        return CONNECTION_FOLDER.resolve(bridge.port() + ".json");
    }

    /** @param pid the server's process, so the studio can skip files a crashed server left */
    private record Connection(String world, int port, String token, String link, long pid, long startedMillis) {
    }
}
