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

package art.arcane.iris.studio.view;

import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.iris.Iris;
import art.arcane.iris.world.event.IrisEngineHotloadEvent;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.studio.StudioWorldRuntime;
import art.arcane.iris.studio.workspace.IrisProject;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BukkitGuiHost implements GuiHost.Provider {
    private final Map<Runnable, Listener> hotloadHooks = new ConcurrentHashMap<>();
    private final VolmitPlugin plugin;
    private final RegionScheduler scheduler;

    private BukkitGuiHost(VolmitPlugin plugin, RegionScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
    }

    public static void install(VolmitPlugin plugin, RegionScheduler scheduler) {
        GuiHost.set(new BukkitGuiHost(plugin, scheduler));
    }

    /**
     * The engine of the open studio project, which reads the pack folder being edited, or else the first
     * Iris world. A normal Iris world runs on its own copy of the pack, made when the world was created.
     */
    @Override
    public Engine findActiveEngine() {
        Engine studioEngine = findStudioEngine();
        if (studioEngine != null) {
            return studioEngine;
        }
        try {
            for (World world : new ArrayList<>(Bukkit.getWorlds())) {
                Engine engine = engineOf(world);
                if (engine != null) {
                    return engine;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    @Override
    public Engine findEngine(UUID worldId) {
        World world = worldId == null ? null : Bukkit.getWorld(worldId);
        return world == null ? null : engineOf(world);
    }

    private static Engine findStudioEngine() {
        try {
            StudioService studio = Iris.service(StudioService.class);
            IrisProject project = studio == null || !studio.isProjectOpen() ? null : studio.getActiveProject();
            StudioWorldRuntime provider = project == null ? null : project.getActiveProvider();
            Engine engine = provider == null ? null : provider.getEngine();
            return engine == null || engine.isClosed() ? null : engine;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Engine engineOf(World world) {
        try {
            PlatformChunkGenerator access = IrisToolbelt.access(world);
            if (access != null && access.getEngine() != null && !access.getEngine().isClosed()) {
                return access.getEngine();
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    @Override
    public void registerHotloadHook(Runnable onHotload) {
        Listener listener = new HotloadListener(onHotload);
        hotloadHooks.put(onHotload, listener);
        plugin.registerListener(listener);
    }

    @Override
    public void unregisterHotloadHook(Runnable onHotload) {
        Listener listener = hotloadHooks.remove(onHotload);
        if (listener != null) {
            plugin.unregisterListener(listener);
        }
    }

    @Override
    public GuiOverlay overlayFor(Engine engine, UUID openerId) {
        return engine == null ? null : new BukkitVisionOverlay(engine, openerId, scheduler);
    }

    private static final class HotloadListener implements Listener {
        private final Runnable onHotload;

        private HotloadListener(Runnable onHotload) {
            this.onHotload = onHotload;
        }

        @EventHandler
        public void on(IrisEngineHotloadEvent event) {
            onHotload.run();
        }
    }
}
