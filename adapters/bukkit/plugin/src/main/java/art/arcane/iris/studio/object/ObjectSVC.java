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

package art.arcane.iris.studio.object;

import art.arcane.iris.integration.ExternalDataSVC;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.world.task.J;
import lombok.Getter;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public class ObjectSVC implements IrisService {
    private static final int BLOCKS_PER_TICK = 1000;

    @Getter
    // Concurrent + global-thread pipeline: pastes publish via J.runGlobal while the undo
    // command arrives on an async pool thread; a plain ArrayDeque was mutated from both.
    private final Deque<Map<Block, BlockData>> undos = new ConcurrentLinkedDeque<>();
    /** What is still to be put back. Only the global thread touches it. */
    private final Map<Block, BlockData> restoring = new LinkedHashMap<>();
    private boolean isRestoring;

    @Override
    public void onEnable() {

    }

    @Override
    public void onDisable() {

    }

    /** Takes a paste right after it was written, on the global thread. */
    public void addChanges(Map<Block, BlockData> oldBlocks) {
        if (oldBlocks.isEmpty()) {
            return;
        }
        Map<Block, BlockData> paste = oldBlocks;
        if (isRestoring) {
            // The paste stands on blocks that were still to be put back, so it takes over what belongs there.
            paste = new HashMap<>(oldBlocks);
            paste.replaceAll((block, data) -> {
                BlockData owed = restoring.remove(block);
                return owed == null ? data : owed;
            });
        }
        undos.add(paste);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void on(WorldUnloadEvent event) {
        undos.removeIf(paste -> paste.keySet().iterator().next().getWorld().equals(event.getWorld()));
        restoring.keySet().removeIf(block -> block.getWorld().equals(event.getWorld()));
    }

    public void revertChanges(int amount) {
        if (!J.runGlobal(() -> revert(amount))) {
            revert(amount);
        }
    }

    private void revert(int amount) {
        Map<Block, BlockData> paste = undos.pollLast();
        for (int taken = 1; paste != null; taken++) {
            // The last paste comes first, so where several overlap a block ends up as it was before the oldest of them.
            restoring.putAll(paste);
            paste = taken < amount ? undos.pollLast() : null;
        }
        if (!isRestoring && !restoring.isEmpty()) {
            isRestoring = true;
            J.s(this::restore);
        }
    }

    private void restore() {
        Iterator<Map.Entry<Block, BlockData>> blocks = restoring.entrySet().iterator();
        for (int restored = 0; restored < BLOCKS_PER_TICK && blocks.hasNext(); restored++) {
            Map.Entry<Block, BlockData> entry = blocks.next();
            Block block = entry.getKey();
            BlockData data = entry.getValue();
            if (!J.runAt(block.getLocation(), () -> restoreBlock(block, data))) {
                IrisLogging.warn("Could not schedule object undo at %d, %d, %d.", block.getX(), block.getY(), block.getZ());
            }
            blocks.remove();
        }
        isRestoring = !restoring.isEmpty();
        if (isRestoring) {
            J.s(this::restore, 1);
        }
    }

    private static void restoreBlock(Block block, BlockData data) {
        if (data instanceof IrisCustomData custom) {
            ExternalDataSVC external = IrisServices.getOrNull(ExternalDataSVC.class);
            if (external != null && external.placeBlock(block, custom.getCustom())) {
                return;
            }
            block.setBlockData(custom.getBase(), false);
            return;
        }
        block.setBlockData(data, false);
    }
}
