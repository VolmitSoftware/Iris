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

package art.arcane.iris.studio.view;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.studio.bridge.StudioBridges;
import art.arcane.iris.world.IrisToolbelt;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.function.Supplier;

/** The worlds studio bridges show: their engines looked up by name, and their bridges closed as they unload. */
public final class BukkitStudioWorlds implements Listener {
    /**
     * The world's engine whenever asked, found by the world's name so the bridge holds neither the world nor its
     * generator; null while no Iris world of that name is loaded.
     */
    public static Supplier<Engine> engines(String worldName) {
        return () -> {
            World world = Bukkit.getWorld(worldName);
            return world == null || !IrisToolbelt.isIrisWorld(world) ? null : IrisToolbelt.access(world).getEngine();
        };
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        StudioBridges.worldClosed(event.getWorld().getName());
    }
}
