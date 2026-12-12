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
import art.arcane.iris.studio.app.StudioAppInstall;
import art.arcane.iris.studio.app.StudioAppInstaller;
import art.arcane.iris.studio.view.GuiHost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Opens the Iris Studio window on a bridge, from the studio checkout the settings name or else from the app the
 * server downloaded at startup, unless server launched windows are off. The app keeps one window:
 * a second start hands its link to the open window and exits. Windows the server started close when it stops, as
 * their bridges go with it. The link reaches the app in its environment, which other users of the machine can't
 * read, unlike its command line.
 */
public final class StudioWindow {
    private static final Path LOG_FILE = Path.of(System.getProperty("user.home"), ".iris", "studio", "window.log");
    private static final String DEFAULT_ELECTRON = "electron";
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
        if (!IrisSettings.get().getGui().isUseServerLaunchedGuis()) {
            return StudioLaunch.SERVER_GUIS_OFF;
        }
        if (GuiHost.isDesktopSuppressed()) {
            return StudioLaunch.NO_DISPLAY;
        }
        IrisSettings.IrisSettingsStudio settings = IrisSettings.get().getStudio();
        String checkout = settings.getStudioApp();
        if (checkout != null && !checkout.isBlank()) {
            return showCheckout(Path.of(checkout), electronBinary(settings), bridge.link(openerId));
        }
        return showDownloaded(bridge.link(openerId));
    }

    private static StudioLaunch showCheckout(Path app, String electron, String link) {
        if (!Files.isRegularFile(app.resolve(BUILT_MAIN))) {
            IrisLogging.warn("Iris Studio is not built in %s; run npm run build there.", app);
            return StudioLaunch.NOT_BUILT;
        }
        return launch(electron, app, link);
    }

    private static StudioLaunch showDownloaded(String link) {
        return switch (StudioAppInstaller.installInBackground()) {
            case READY -> {
                StudioAppInstall install = StudioAppInstaller.installed();
                yield launch(install.electron().toString(), install.app(), link);
            }
            case NOT_STARTED, DOWNLOADING -> StudioLaunch.DOWNLOADING;
            case DOWNLOAD_OFF -> StudioLaunch.DOWNLOAD_OFF;
            case NO_DISPLAY -> StudioLaunch.NO_DISPLAY;
            case UNAVAILABLE -> {
                IrisLogging.warn("Studio app unavailable: %s", StudioAppInstaller.unavailableReason());
                yield StudioLaunch.UNAVAILABLE;
            }
        };
    }

    private static StudioLaunch launch(String electron, Path app, String link) {
        try {
            STARTED.removeIf(process -> !process.isAlive());
            STARTED.add(start(electron, app, link));
            return StudioLaunch.OPENED;
        } catch (IOException error) {
            IrisLogging.warn("Could not open Iris Studio: %s", error.getMessage());
            return StudioLaunch.FAILED_TO_START;
        }
    }

    public static synchronized void closeAll() {
        STARTED.forEach(Process::destroy);
        STARTED.clear();
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    private static Process start(String electron, Path app, String link) throws IOException {
        Files.createDirectories(LOG_FILE.getParent());
        List<String> command = new ArrayList<>(List.of(electron, app.toString()));
        if (isLinux()) {
            command.add(LINUX_DISPLAY_SWITCH);
        }
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.to(LOG_FILE.toFile()));
        builder.environment().remove(RUN_AS_PLAIN_NODE);
        builder.environment().put(LINK_VARIABLE, link);
        return builder.start();
    }

    private static String electronBinary(IrisSettings.IrisSettingsStudio settings) {
        String electron = settings.getElectron();
        return electron == null || electron.isBlank() ? DEFAULT_ELECTRON : electron;
    }
}
