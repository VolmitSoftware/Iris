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

package art.arcane.iris.pack.datapack;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bootstrap.ServerProperties;
import art.arcane.iris.platform.bukkit.BukkitOperatorRestartNotice;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.BukkitServerRestart;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.BukkitMinecraftVersion;
import art.arcane.iris.platform.bukkit.nms.MinecraftVersion;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.IrisWorlds;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.task.TaskScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Server;

/** Wires the datapack services of a Bukkit server to its live settings, platform binding, level and scheduler. */
public final class BukkitDatapackServices {
    private BukkitDatapackServices() {
    }

    public static DatapackServices create(TaskScheduler scheduler) {
        PlatformSource platform = IrisPlatforms.live();
        DatapackEnvironment environment = new DatapackEnvironment(
                IrisSettings::get,
                platform,
                new DatapackLocations(platform, IrisWorldStorage::levelRoot),
                new InstalledIrisPacks(platform, () -> IrisWorlds.get().getPacks()),
                (levelName, levelRoot) -> BukkitWorldConfiguration.readIrisGeneratorBindings(
                        ServerProperties.BUKKIT_YML, levelName, levelRoot),
                new BukkitWorldgenRegistry(INMS::get),
                () -> serverMinecraftVersion(Bukkit.getServer()),
                BukkitDatapackServices::pluginEnabled,
                BukkitPlatform::console);
        return DatapackServices.create(
                environment,
                runtime -> new BukkitServerRestart(runtime, scheduler),
                new BukkitOperatorRestartNotice());
    }

    static boolean pluginEnabled() {
        return BukkitPlatform.hasPlugin() && BukkitPlatform.plugin().isEnabled();
    }

    static String serverMinecraftVersion(Server server) {
        MinecraftVersion detected = BukkitMinecraftVersion.detect(server);
        return detected == null ? null : detected.value();
    }

    /** Publishes the services to the callers that are not handed them and still reach them through the registry. */
    public static void register(DatapackServices datapacks) {
        IrisServices.register(LoadedDatapackRuntime.class, datapacks.runtime());
        IrisServices.register(ServerRestart.class, datapacks.restart());
        IrisServices.register(IrisDatapackInstaller.class, datapacks.installer());
        IrisServices.register(InstalledDatapackVerifier.class, datapacks.verifier());
        IrisServices.register(DatapackIngestService.class, datapacks.ingest());
    }
}
