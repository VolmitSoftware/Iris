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

package art.arcane.iris.modded.regeneration;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedPlatformWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeTerrainReceipts;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;

public final class RegenerationSnapshot {
    private final LevelChunk chunk;
    private final Runnable restoreSections;
    private final List<BlockEntity> tiles;

    public RegenerationSnapshot(NativeWorld level, int x, int z) {
        chunk = ((ModdedPlatformWorld) level).level().getChunk(x, z);
        restoreSections = RegenerationSections.capture(chunk);
        tiles = new ArrayList<>(chunk.getBlockEntities().values());
    }

    public void persist(long activation, byte[] bytes) {
        NativeTerrainReceipts.persistStructureActivation(chunk, activation);
        NativeTerrainReceipts.persist(chunk, bytes);
    }

    public void restore() {
        restoreSections.run();
        for (var pos : new ArrayList<>(chunk.getBlockEntities().keySet())) {
            chunk.removeBlockEntity(pos);
        }
        for (var tile : tiles) {
            tile.clearRemoved();
            chunk.setBlockEntity(tile);
        }
    }
}
