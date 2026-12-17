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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.view.GuiHost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Opens the Iris Studio window on a bridge from the studio checkout the settings name, for working on the studio
 * itself, unless server launched windows are off. Without a checkout the server opens nothing: players run the
 * installed app and connect it with the bridge link. The app keeps one window: a second start hands its link to the
 * open window and exits. Windows the server started close when it stops, as their bridges go with it. The link
 * reaches the app in its environment, which other users of the machine can't read, unlike its command line.
 */
public final class StudioWindow {
    /** Where players get the installed app; each Iris release carries the studio built for it. */
    public static final String DOWNLOAD_PAGE = "https://github.com/VolmitSoftware/Iris/releases/latest";
    private static final Path LOG_FILE = Path.of(System.getProperty("user.home"), ".iris", "studio", "window.log");
    private static final String BUILT_MAIN = "out/main/index.js";
    /** Set by terminals that are Electron apps themselves; left in, Electron would start as plain Node with no window. */
    private static final String RUN_AS_PLAIN_NODE = "ELECTRON_RUN_AS_NODE";
    /** Read by the app's main process; the name is part of the app's contract with the server. */
    private static final String LINK_VARIABLE = "IRIS_STUDIO_LINK";
    /** The app restarts itself on Linux unless started on X11, which would leave the server a process that already ended. */
    private static final String LINUX_DISPLAY_SWITCH = "--ozone-platform=x11";
    private static final List<Process> STARTED = new ArrayList<>();

    private StudioWindow() {
    }

    /** @param openerId the player the window's teleports move, or null for the console */
    public static synchronized StudioLaunch show(StudioBridge bridge, UUID openerId) {
        IrisSettings.IrisSettingsStudio settings = IrisSettings.get().getStudio();
        String checkout = settings.getStudioApp();
        if (checkout == null || checkout.isBlank()) {
            return StudioLaunch.LINK_ONLY;
        }
        if (!IrisSettings.get().getGui().isUseServerLaunchedGuis()) {
            return StudioLaunch.SERVER_GUIS_OFF;
        }
        return showCheckout(Path.of(checkout), settings.getElectron(), bridge.link(openerId));
    }

    private static StudioLaunch showCheckout(Path app, String configuredElectron, String link) {
        if (!Files.isRegularFile(app.resolve(BUILT_MAIN))) {
            IrisLogging.warn("Iris Studio is not built in %s; run npm run build there.", app);
            return StudioLaunch.NOT_BUILT;
        }
        String operatingSystem = System.getProperty("os.name", "");
        Optional<Path> electron = ElectronLocator.locate(app, configuredElectron, System.getenv("PATH"), isWindows(operatingSystem));
        if (electron.isEmpty()) {
            IrisLogging.warn("No Electron for the studio checkout in %s: run npm install there, or set studio.electron.", app);
            return StudioLaunch.ELECTRON_MISSING;
        }
        if (GuiHost.isDesktopSuppressed() || !hasDisplay(operatingSystem, System.getenv())) {
            return StudioLaunch.NO_DISPLAY;
        }
        return launch(electron.get(), app, link, isLinux(operatingSystem));
    }

    private static StudioLaunch launch(Path electron, Path app, String link, boolean linux) {
        try {
            STARTED.removeIf(process -> !process.isAlive());
            STARTED.add(start(electron, app, link, linux));
            return StudioLaunch.OPENED;
        } catch (IOException error) {
            IrisLogging.warn("Could not open Iris Studio with %s: %s", electron, error.getMessage());
            return StudioLaunch.FAILED_TO_START;
        }
    }

    public static synchronized void closeAll() {
        STARTED.forEach(Process::destroy);
        STARTED.clear();
    }

    private static Process start(Path electron, Path app, String link, boolean linux) throws IOException {
        Files.createDirectories(LOG_FILE.getParent());
        List<String> command = new ArrayList<>(List.of(electron.toString(), app.toString()));
        if (linux) {
            command.add(LINUX_DISPLAY_SWITCH);
        }
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.to(LOG_FILE.toFile()));
        builder.environment().remove(RUN_AS_PLAIN_NODE);
        builder.environment().put(LINK_VARIABLE, link);
        return builder.start();
    }

    private static boolean isWindows(String operatingSystem) {
        return operatingSystem.toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean isLinux(String operatingSystem) {
        return operatingSystem.toLowerCase(Locale.ROOT).contains("linux");
    }

    static boolean hasDisplay(String operatingSystem, Map<String, String> environment) {
        String os = operatingSystem.toLowerCase(Locale.ROOT);
        if (os.contains("win") || os.contains("mac")) {
            return true;
        }
        return isSet(environment.get("DISPLAY")) || isSet(environment.get("WAYLAND_DISPLAY"));
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }
}
