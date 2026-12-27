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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.placement.IrisStructurePlacement;

/** A placement that starts in a chunk. The key tells it apart from all others of the world. */
record StructureStart(ObjectContinuationBundle.PlacementKey key, IrisStructurePlacement placement) {
    /** @param ordinal which one of the placements that start in the chunk it is */
    static StructureStart of(int chunkX, int chunkZ, int ordinal, IrisStructurePlacement placement) {
        return new StructureStart(new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.STRUCTURE, chunkX, chunkZ, ordinal), placement);
    }

    int chunkX() {
        return key.sourceChunkX();
    }

    int chunkZ() {
        return key.sourceChunkZ();
    }
}
