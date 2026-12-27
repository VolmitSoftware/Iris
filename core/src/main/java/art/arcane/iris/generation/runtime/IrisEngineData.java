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

import art.arcane.iris.world.entity.IrisSpawnerCooldowns;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.KSet;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class IrisEngineData extends IrisSpawnerCooldowns {
    private IrisEngineStatistics statistics = new IrisEngineStatistics();
    private KMap<Long, IrisSpawnerCooldowns> chunks = new KMap<>();
    private Long seed = null;
    /** The chunks of structures a map already leads to, so that the next map leads to another one. */
    private KSet<Long> mapped = new KSet<>();

    public IrisSpawnerCooldowns getChunk(int x, int z) {
        return chunks.computeIfAbsent(Cache.key(x, z), k -> new IrisSpawnerCooldowns());
    }

    public void cleanup(Engine engine) {
        super.cleanup(engine);

        chunks.values().removeIf(chunk -> {
            chunk.cleanup(engine);
            return chunk.isEmpty();
        });
    }
}
