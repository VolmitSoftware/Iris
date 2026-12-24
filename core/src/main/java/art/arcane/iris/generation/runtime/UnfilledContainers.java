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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.BukkitBlockResolution;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.world.task.J;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps a container closed until its chunk has received its loot, then opens it for the player who clicked it. */
final class UnfilledContainers {
    private static final double FARTHEST_OPENING_SQUARED = 64D;

    private final IrisWorldManager manager;
    private final Map<UUID, Block> waiting = new ConcurrentHashMap<>();

    UnfilledContainers(IrisWorldManager manager) {
        this.manager = manager;
    }

    void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.useInteractedBlock() == Event.Result.DENY || isReady(block)) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || !opens(player, block)) {
            return;
        }
        event.setCancelled(true);
        if (waiting.put(player.getUniqueId(), block) == null) {
            waitForLoot(player);
        }
    }

    /** Keeps a container from being broken, and its loot from being lost, before the loot has arrived. */
    void onBreak(BlockBreakEvent event) {
        if (!event.isCancelled() && !isReady(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    private boolean isReady(Block block) {
        return !IrisSettings.get().getWorld().isPostLoadBlockUpdates()
                || !BukkitBlockResolution.isStorageChest(block.getBlockData())
                || fill(block);
    }

    /** Asks for the loot of the container, which for a double chest may come with the chunk of its other half. */
    private boolean fill(Block block) {
        boolean filled = fillChunkOf(block);
        Block otherHalf = EngineBukkitOps.connectedHalf(block);
        return otherHalf == null ? filled : fillChunkOf(otherHalf) && filled;
    }

    private boolean fillChunkOf(Block block) {
        int chunkX = block.getX() >> 4;
        int chunkZ = block.getZ() >> 4;
        if (manager.chunkMaintenance.isUpdated(chunkX, chunkZ)) {
            return true;
        }
        manager.chunkMaintenance.scheduleChunkUpdate(block.getWorld(), chunkX, chunkZ);
        return manager.chunkMaintenance.hasFailed(chunkX, chunkZ);
    }

    private static boolean opens(Player player, Block block) {
        PlayerInventory hands = player.getInventory();
        boolean usesItem = player.isSneaking()
                && (hands.getItemInMainHand().getType() != Material.AIR || hands.getItemInOffHand().getType() != Material.AIR);
        if (usesItem || player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        boolean covered = block.getBlockData() instanceof Chest && block.getRelative(BlockFace.UP).getBlockData().isOccluding();
        return !covered && block.getState() instanceof Container container && !container.isLocked();
    }

    private void waitForLoot(Player player) {
        Runnable forget = () -> waiting.remove(player.getUniqueId());
        boolean scheduled = J.runEntity(player, manager.managedTask("bukkit_world_manager_container_opening", () -> {
            Block block = waiting.get(player.getUniqueId());
            boolean reachable = isReachable(player, block);
            if (reachable && !fill(block)) {
                waitForLoot(player);
                return;
            }
            forget.run();
            if (reachable && block.getState() instanceof Container container) {
                player.openInventory(container.getInventory());
            }
        }, forget), 1, forget);
        if (!scheduled) {
            forget.run();
        }
    }

    private static boolean isReachable(Player player, Block block) {
        return player.isOnline() && player.getWorld().equals(block.getWorld())
                && player.getLocation().distanceSquared(block.getLocation()) <= FARTHEST_OPENING_SQUARED;
    }
}
