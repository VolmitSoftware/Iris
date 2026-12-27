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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Rolls the placements of a chunk one after the other. Each gets a random of its own, so what one draws never moves another. */
final class ObjectRolls {
    private final ObjectSeparation separation;
    private final IrisData data;
    private final int chunkX;
    private final int chunkZ;
    private final Map<List<String>, Integer> turns = new HashMap<>();

    ObjectRolls(ObjectSeparation separation, IrisData data, int chunkX, int chunkZ) {
        this.separation = separation;
        this.data = data;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
    }

    /** Where the placement goes in the chunk; empty when its chance or another object too close by rules it out. */
    Optional<ObjectSeparation.Roll> next(IrisObjectPlacement placement) {
        int turn = turns.merge(placement.getPlace(), 1, Integer::sum) - 1;
        return placement.isCompatExcluded(data) ? Optional.empty() : separation.roll(chunkX, chunkZ, placement, turn);
    }
}
