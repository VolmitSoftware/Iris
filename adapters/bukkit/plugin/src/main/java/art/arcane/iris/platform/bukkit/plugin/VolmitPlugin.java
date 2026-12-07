/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.platform.bukkit.plugin;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@SuppressWarnings("EmptyMethod")
public abstract class VolmitPlugin extends JavaPlugin implements Listener {
    public static final boolean bad = false;
    private final List<Runnable> postShutdown = new ArrayList<>();

    public static VolmitPlugin hosted() {
        Plugin plugin = BukkitPlatform.plugin();
        if (plugin instanceof VolmitPlugin host) {
            return host;
        }
        throw new IllegalStateException("Hosted Iris plugin is not a VolmitPlugin");
    }

    public File getJarFile() {
        return getFile();
    }

    public void postShutdown(Runnable r) {
        postShutdown.add(r);
    }

    public void runPostShutdown() {
        postShutdown.forEach(Runnable::run);
    }

    public void l(Object l) {
        IrisLogging.info(String.valueOf(l));
    }

    public void w(Object l) {
        IrisLogging.warn(String.valueOf(l));
    }

    public void f(Object l) {
        IrisLogging.error(String.valueOf(l));
    }

    public void v(Object l) {
        IrisLogging.debug(String.valueOf(l));
    }

    public void onEnable() {
        Scheduler.runAsync(this::outputInfo);
        registerListener(this);
        start();
    }

    public void unregisterAll() {
        unregisterListeners();
    }

    private void outputInfo() {
        try {
            outputPluginInfo();
        } catch (Exception e) {
            IrisLogging.reportError(e);

        }
    }

    private void outputPluginInfo() throws IOException {
        FileConfiguration fc = new YamlConfiguration();
        fc.set("version", versionOf(this));
        fc.set("name", getName());
        fc.save(getDataFile("info", "plugin.yml"));
    }

    @Override
    public void onDisable() {
        stop();
        Scheduler.cancelPluginTasks();
        unregisterListener(this);
        unregisterAll();
    }

    public String getTag() {
        if (bad) {
            return "";
        }
        return getTag("");
    }

    public void registerListener(Listener l) {
        IrisLogging.debug("Register Listener " + l.getClass().getSimpleName());
        Bukkit.getPluginManager().registerEvents(l, this);
    }

    public void unregisterListener(Listener l) {
        IrisLogging.debug("Register Listener " + l.getClass().getSimpleName());
        HandlerList.unregisterAll(l);
    }

    public void unregisterListeners() {
        if (bad) {
            return;
        }
        HandlerList.unregisterAll((Listener) this);
    }

    public File getDataFile(String... strings) {
        File f = new File(getDataFolder(), String.join(File.separator, strings));
        f.getParentFile().mkdirs();
        return f;
    }

    public File getDataFileList(String pre, String[] strings) {
        File f = new File(getDataFolder(), String.join(File.separator, prefixed(pre, strings)));
        f.getParentFile().mkdirs();
        return f;
    }

    public File getDataFolder(String... strings) {
        if (strings.length == 0) {
            return super.getDataFolder();
        }

        File f = new File(getDataFolder(), String.join(File.separator, strings));
        f.mkdirs();

        return f;
    }

    public File getDataFolderNoCreate(String... strings) {
        if (strings.length == 0) {
            return super.getDataFolder();
        }

        File f = new File(getDataFolder(), String.join(File.separator, strings));

        return f;
    }

    public File getDataFolderList(String pre, String[] strings) {
        File f = new File(getDataFolder(), String.join(File.separator, prefixed(pre, strings)));
        f.mkdirs();

        return f;
    }

    private static List<String> prefixed(String pre, String[] strings) {
        List<String> path = new ArrayList<>(strings.length + 1);
        path.add(pre);
        path.addAll(Arrays.asList(strings));
        return path;
    }

    public abstract void start();

    public abstract void stop();

    public abstract String getTag(String subTag);

    // Paper deprecates the plugin description, but Spigot has no other source for the version.
    @SuppressWarnings("deprecation")
    public static String versionOf(Plugin plugin) {
        return plugin.getDescription().getVersion();
    }
}
