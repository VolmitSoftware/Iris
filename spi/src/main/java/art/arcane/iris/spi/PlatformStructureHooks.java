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

package art.arcane.iris.spi;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import java.util.List;
import art.arcane.volmlib.nativelib.terrain.JigsawSourceMetadata;

/**
 * Neutral access to the host platform's structure registries. Safe from any thread.
 * <p>
 * Internal to Iris; not a published integration surface.
 */
public interface PlatformStructureHooks {
    /**
     * Every registered structure key. Never null.
     */
    List<String> structureKeys();

    /**
     * Registered jigsaw structure keys - the subset of {@link #structureKeys()} assembled from template pools.
     * Empty when the adapter cannot distinguish them.
     */
    default List<String> jigsawStructureKeys() {
        return List.of();
    }

    /**
     * Registered jigsaw template pool keys. Empty when the adapter cannot enumerate them.
     */
    default List<String> templatePoolKeys() {
        return List.of();
    }

    default JigsawSourceMetadata jigsawSourceMetadata(String structureKey) {
        throw new UnsupportedOperationException("The active platform does not expose registered jigsaw metadata");
    }

    default int templatePoolHorizontalSpan(String templatePoolKey) {
        throw new UnsupportedOperationException("The active platform does not expose registered template pool spans");
    }

    default int jigsawStartPoolHorizontalSpan(String structureKey, String templatePoolKey) {
        return templatePoolHorizontalSpan(templatePoolKey);
    }

    /**
     * Every registered structure-set key, the placement grouping that decides structure spacing. Never null.
     */
    List<String> structureSetKeys();

    /**
     * Biome keys the given structure is allowed to generate in. Empty when the structure is unknown or declares
     * no biome filter. Never null.
     */
    List<String> structureBiomeKeys(String structureKey);

    /**
     * Structure keys actually reachable in {@code world}, after its dimension's structure sets and biome filter
     * are applied. Narrower than {@link #structureKeys()}. Never null.
     */
    List<String> reachableStructureKeys(NativeWorld world);

    /**
     * Biome keys the world's biome source can emit. Never null.
     */
    List<String> possibleBiomeKeys(NativeWorld world);


}
