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

package art.arcane.iris.studio.edit;

import art.arcane.iris.world.task.J;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

public final class BlockSignal {
    private BlockSignal() {
    }

    private static void show(Block block, int ticks) {
        Location tg = block.getLocation().clone().add(0.5, 0, 0.5);
        FallingBlock e;
        try {
            e = block.getWorld().spawnFallingBlock(tg, block.getBlockData());
        } catch (Throwable spawnFailure) {
            sendBlockRefresh(block);
            throw spawnFailure;
        }
        e.setGravity(false);
        e.setInvulnerable(true);
        e.setGlowing(true);
        e.setDropItem(false);
        e.setHurtEntities(false);
        e.setSilent(true);
        e.setTicksLived(1);
        e.setVelocity(new Vector(0, 0, 0));
        Location blockLocation = block.getLocation();
        Runnable removeTask = () -> {
            if (!J.runEntity(e, e::remove) && !e.isDead()) {
                e.remove();
            }
            sendBlockRefresh(block);
        };
        boolean scheduled = J.runAt(blockLocation, removeTask, ticks);
        if (!scheduled && !J.isFolia()) {
            J.s(removeTask, ticks);
        } else if (!scheduled) {
            removeTask.run();
        }
    }

    public static void of(World world, int x, int y, int z, int ticks) {
        if (world == null) {
            return;
        }

        Location location = new Location(world, x, y, z);
        Runnable createTask = () -> show(world.getBlockAt(x, y, z), ticks);
        if (!J.runAt(location, createTask)) {
            if (!J.isFolia()) {
                J.s(createTask);
            }
        }
    }

    private static void sendBlockRefresh(Block block) {
        if (block == null) {
            return;
        }

        Location location = block.getLocation();
        BlockData blockData = block.getBlockData();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.getWorld().equals(location.getWorld())) {
                continue;
            }

            J.runEntity(player, () -> player.sendBlockChange(location, blockData));
        }
    }
}
