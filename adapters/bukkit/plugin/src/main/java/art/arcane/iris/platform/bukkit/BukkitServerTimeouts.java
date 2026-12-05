/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.platform.bukkit;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.iris.world.task.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Raises the Spigot keep-alive timeout and the Paper watchdog delay so long Iris operations do not get the server
 * killed, or puts back the values Iris replaced when the user manages them again.
 */
public final class BukkitServerTimeouts {
    private static final String SPIGOT_TIMEOUT_KEY = "settings.timeout-time";
    private static final String PAPER_WATCHDOG_KEY = "watchdog.early-warning-delay";
    private static final long MINIMUM_SPIGOT_TIMEOUT_SECONDS = TimeUnit.MINUTES.toSeconds(5);
    private static final long MINIMUM_PAPER_WATCHDOG_MILLIS = TimeUnit.MINUTES.toMillis(3);
    private static final String RECOVERY_FILE = "server-timeouts.json";

    private final Supplier<IrisSettings> settings;
    private final PlatformSource platform;

    public BukkitServerTimeouts(Supplier<IrisSettings> settings, PlatformSource platform) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.platform = Objects.requireNonNull(platform, "platform");
    }

    public void apply() {
        IrisSettings.IrisSettingsAutoconfiguration autoConfiguration = settings.get().getAutoConfiguration();
        applySpigotTimeout(autoConfiguration.isConfigureSpigotTimeoutTime());
        applyPaperWatchdog(autoConfiguration.isConfigurePaperWatchdogDelay());
    }

    private void applySpigotTimeout(boolean managedByIris) {
        if (managedByIris) {
            Throwable failure = Scheduler.attemptCatch(this::increaseKeepAliveSpigot);
            if (failure != null) {
                IrisLogging.reportError("Unable to persist the Spigot timeout setting.", failure);
            }
            return;
        }
        Throwable failure = Scheduler.attemptCatch(() -> timeoutConfiguration().restore(
                SPIGOT_TIMEOUT_KEY, serverConfigurationOption("spigot-settings"), spigotConfiguration()));
        if (failure != null) {
            IrisLogging.reportError("Unable to restore the Spigot timeout setting.", failure);
        }
    }

    private void applyPaperWatchdog(boolean managedByIris) {
        if (managedByIris && BukkitPlatform.isPaperServer()) {
            Throwable failure = Scheduler.attemptCatch(this::increasePaperWatchdog);
            if (failure != null) {
                IrisLogging.reportError("Unable to persist the Paper watchdog setting.", failure);
            }
        } else if (!managedByIris) {
            Throwable failure = Scheduler.attemptCatch(() -> timeoutConfiguration().restore(
                    PAPER_WATCHDOG_KEY, null, null));
            if (failure != null) {
                IrisLogging.reportError("Unable to restore the Paper watchdog setting.", failure);
            }
        }
    }

    private void increaseKeepAliveSpigot() throws IOException, ReflectiveOperationException {
        increaseKeepAliveSpigot(serverConfigurationOption("spigot-settings"), spigotConfiguration(), timeoutConfiguration());
    }

    private void increasePaperWatchdog() throws IOException, InvalidConfigurationException, ReflectiveOperationException {
        increasePaperWatchdog(serverConfigurationOption("paper-settings-directory").resolve("paper-global.yml"), timeoutConfiguration());
    }

    private ServerTimeoutConfiguration timeoutConfiguration() {
        return new ServerTimeoutConfiguration(platform.get().dataFolder().toPath().resolve(RECOVERY_FILE));
    }

    // Paper marks Server.Spigot for removal, but it is the only way to reach spigot.yml on Spigot itself.
    @SuppressWarnings("removal")
    private static YamlConfiguration spigotConfiguration() {
        return Bukkit.spigot().getConfig();
    }

    static void increaseKeepAliveSpigot(Path file, YamlConfiguration configuration, ServerTimeoutConfiguration timeouts) throws IOException {
        long previous = configuration.getLong(SPIGOT_TIMEOUT_KEY);
        long minimum = MINIMUM_SPIGOT_TIMEOUT_SECONDS;
        if (previous >= minimum) {
            return;
        }
        timeouts.raise(file, configuration, SPIGOT_TIMEOUT_KEY, minimum);
        IrisLogging.warn("Updated " + file + " settings.timeout-time: " + previous + " -> " + minimum
                + " seconds. Takes effect after a server restart.");
        IrisLogging.warn("Disable autoConfiguration.configureSpigotTimeoutTime in iris.json to manage this setting yourself.");
    }

    static void increasePaperWatchdog(Path file, ServerTimeoutConfiguration timeouts) throws IOException, InvalidConfigurationException {
        YamlConfiguration configuration = new YamlConfiguration();
        configuration.load(file.toFile());
        long previous = configuration.getLong(PAPER_WATCHDOG_KEY);
        long minimum = MINIMUM_PAPER_WATCHDOG_MILLIS;
        if (previous >= minimum) {
            return;
        }
        timeouts.raise(file, configuration, PAPER_WATCHDOG_KEY, minimum);
        IrisLogging.warn("Updated " + file + " watchdog.early-warning-delay: " + previous + " -> " + minimum
                + " milliseconds. Takes effect after a server restart.");
        IrisLogging.warn("Disable autoConfiguration.configurePaperWatchdogDelay in iris.json to manage this setting yourself.");
    }

    static Path serverConfigurationOption(String name) throws ReflectiveOperationException, IOException {
        Server server = Bukkit.getServer();
        Object console = server.getClass().getMethod("getServer").invoke(server);
        Object options = console.getClass().getField("options").get(console);
        Object value = options.getClass().getMethod("valueOf", String.class).invoke(options, name);
        if (!(value instanceof File file)) {
            throw new IOException("Server option " + name + " did not provide a configuration path.");
        }
        return file.toPath().toAbsolutePath().normalize();
    }
}
