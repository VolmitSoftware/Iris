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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.world.event.IrisEngineHotloadEvent;
import art.arcane.iris.localization.C;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.J;
import art.arcane.iris.configuration.IrisSettings;
import io.papermc.lib.PaperLib;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldSaveEvent;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public abstract class EngineAssignedWorldManager extends EngineAssignedComponent implements EngineWorldManager, BukkitEngineWorldManager, Listener {
    private final Object managerLifecycleLock;
    private final AtomicBoolean started;
    private boolean listenerRegistered;
    private boolean closeRequested;
    private int taskId;

    public EngineAssignedWorldManager() {
        super(null, null);
        managerLifecycleLock = new Object();
        started = new AtomicBoolean(false);
        taskId = -1;
    }

    public EngineAssignedWorldManager(Engine engine) {
        super(engine, "World");
        managerLifecycleLock = new Object();
        started = new AtomicBoolean(false);
        taskId = -1;
    }

    @Override
    public void start() {
        synchronized (managerLifecycleLock) {
            if (started.get()) {
                return;
            }
            if (closeRequested) {
                throw new IllegalStateException("Cannot restart a closed Iris world manager.");
            }

            started.set(true);
            try {
                listenerRegistered = true;
                registerManagerListener();
                taskId = scheduleManagerTick(() -> runManagerTask("bukkit_world_manager_tick", this::onTick));
            } catch (Throwable e) {
                started.set(false);
                closeRequested = true;
                Throwable cleanupFailure = closeManagerResources();
                if (cleanupFailure != null) {
                    e.addSuppressed(cleanupFailure);
                }
                throw propagate(e);
            }
        }
    }

    @EventHandler
    public void on(IrisEngineHotloadEvent e) {
        if (e.getEngine() != getEngine()) {
            return;
        }
        runManagerTask("bukkit_world_manager_hotload_event", () -> {
            for (Player player : BukkitWorldBinding.players(e.getEngine().getWorld())) {
                J.runEntity(player, () -> {
                    if (!player.isOnline() || !player.getWorld().equals(BukkitWorldBinding.world(e.getEngine().getWorld()))) {
                        return;
                    }
                    if (IrisSettings.get().getGeneral().isCommandSounds()) {
                        player.playSound(player.getLocation(), "minecraft:block.note_block.chime", 0.35f, 1.35f);
                    }
                    VolmitSender sender = new VolmitSender(player);
                    String message = C.IRIS + IrisLanguage.text(RuntimeUiMessages.ENGINE_HOTLOADED);
                    if (PaperLib.isSpigot()) {
                        sender.sendAction(message);
                    } else {
                        // CraftBukkit lacks the Spigot action bar API.
                        sender.sendMessage(message);
                    }
                });
            }
        });
    }

    @EventHandler
    public void on(WorldSaveEvent e) {
        runManagerTask("bukkit_world_manager_save", () -> {
            if (e.getWorld().equals(BukkitWorldBinding.world(getTarget().getWorld()))) {
                getEngine().requestSave();
            }
        });
    }

    @EventHandler
    public void on(BlockBreakEvent e) {
        runManagerTask("bukkit_world_manager_block_break", () -> {
            if (e.getPlayer().getWorld().equals(BukkitWorldBinding.world(getTarget().getWorld()))) {
                onBlockBreak(e);
            }
        });
    }

    @EventHandler
    public void on(BlockPlaceEvent e) {
        runManagerTask("bukkit_world_manager_block_place", () -> {
            if (e.getPlayer().getWorld().equals(BukkitWorldBinding.world(getTarget().getWorld()))) {
                onBlockPlace(e);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void on(PlayerTeleportEvent e) {
        Engine engine = getEngine();
        if (!BukkitPlatform.isPaperServer()
                || !engine.isStudio()
                || e.getCause() != PlayerTeleportEvent.TeleportCause.COMMAND) {
            return;
        }

        Location destination = e.getTo();
        World targetWorld = BukkitWorldBinding.world(getTarget().getWorld());
        if (destination == null || targetWorld == null || !targetWorld.equals(destination.getWorld())) {
            return;
        }
        if (engine.isShuttingDown()) {
            e.setCancelled(true);
            return;
        }

        int chunkX = destination.getBlockX() >> 4;
        int chunkZ = destination.getBlockZ() >> 4;
        if (targetWorld.isChunkLoaded(chunkX, chunkZ)) {
            return;
        }

        teleportAsync(e);
    }

    /**
     * The dragon breaks almost every block that it flies through, and an end crystal those around it. A generated End
     * keeps all of them from the dragon, and the towers of its own crystals from their explosion.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void on(EntityExplodeEvent e) {
        Entity entity = e.getEntity();
        World world = entity.getWorld();
        if (world.getEnvironment() != World.Environment.THE_END || !world.equals(BukkitWorldBinding.world(getTarget().getWorld()))) {
            return;
        }
        if (entity instanceof EnderDragon) {
            e.setCancelled(true);
        } else if (entity instanceof EnderCrystal && isOwnCrystal(entity.getLocation())) {
            e.blockList().clear();
        }
    }

    private boolean isOwnCrystal(Location place) {
        return getEngine().getComplex().getDragonCrystals().stream().anyMatch(crystal -> crystal.x() == place.getBlockX()
                && crystal.y() == place.getBlockY() && crystal.z() == place.getBlockZ());
    }

    @EventHandler
    public void on(ChunkLoadEvent e) {
        runManagerTask("bukkit_world_manager_chunk_load", () -> {
            if (e.getChunk().getWorld().equals(BukkitWorldBinding.world(getTarget().getWorld()))) {
                onChunkLoad(e.getChunk(), e.isNewChunk());
            }
        });
    }

    @EventHandler
    public void on(ChunkUnloadEvent e) {
        runManagerTask("bukkit_world_manager_chunk_unload", () -> {
            if (e.getChunk().getWorld().equals(BukkitWorldBinding.world(getTarget().getWorld()))) {
                onChunkUnload(e.getChunk());
            }
        });
    }

    @Override
    public void close() {
        Throwable failure;
        synchronized (managerLifecycleLock) {
            closeRequested = true;
            started.set(false);
            failure = closeManagerResources();
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to completely stop the Iris world manager.", failure);
        }
    }

    protected void registerManagerListener() {
        BukkitPlatform.volmitPlugin().registerListener(this);
    }

    protected int scheduleManagerTick(Runnable tick) {
        return J.sr(tick, 1);
    }

    protected void unregisterManagerListener() {
        BukkitPlatform.volmitPlugin().unregisterListener(this);
    }

    protected void cancelManagerTick(int scheduledTaskId) {
        J.csr(scheduledTaskId);
    }

    private Throwable closeManagerResources() {
        Throwable failure = null;
        if (listenerRegistered) {
            try {
                unregisterManagerListener();
                listenerRegistered = false;
            } catch (Throwable e) {
                failure = e;
            }
        }
        if (taskId != -1) {
            try {
                cancelManagerTick(taskId);
                taskId = -1;
            } catch (Throwable e) {
                if (failure == null) {
                    failure = e;
                } else if (failure != e) {
                    failure.addSuppressed(e);
                }
            }
        }
        return failure;
    }

    private RuntimeException propagate(Throwable failure) {
        if (failure instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(failure);
    }

    protected boolean runManagerTask(String operation, Runnable task) {
        if (!started.get()) {
            return false;
        }
        return EngineLifecycleTasks.run(getEngine(), operation, task);
    }

    protected <T> T callManagerTask(String operation, Supplier<T> task, T unavailable) {
        if (!started.get()) {
            return unavailable;
        }
        return EngineLifecycleTasks.call(getEngine(), operation, task, unavailable);
    }

    protected boolean isManagerStarted() {
        return started.get();
    }
}
