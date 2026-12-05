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

import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.placement.PlacedObject;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/** The objects and points of interest an engine placed, and the pack placements they came from. */
public interface EngineObjectPlacements extends DataProvider {
    IrisComplex getComplex();

    IrisDimension getDimension();

    EngineMantle getMantle();

    @ChunkCoordinates
    Set<String> getObjectsAt(int x, int z);

    @ChunkCoordinates
    Set<ChunkGenerationSemantics.PointOfInterest> getPOIsAt(int x, int z);

    default String getObjectPlacementKey(int x, int y, int z) {
        PlacedObject o = getObjectPlacement(x, y, z);

        if (o != null && o.getObject() != null) {
            return o.getObject().getLoadKey() + "@" + o.getId();
        }

        MantleChunk<Matter> chunk = getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            String raw = chunk.get(x & 15, y, z & 15, String.class);
            return (raw == null || raw.isEmpty()) ? null : raw;
        } finally {
            chunk.release();
        }
    }

    default PlacedObject getObjectPlacement(int x, int y, int z) {
        MantleChunk<Matter> chunk = getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            return getObjectPlacement(x, y, z, chunk);
        } finally {
            chunk.release();
        }
    }

    default PlacedObject getObjectPlacement(int x, int y, int z, MantleChunk<Matter> chunk) {
        String objectAt = chunk.get(x & 15, y, z & 15, String.class);
        return resolveObjectPlacementMarker(x, z, objectAt);
    }

    default PlacedObject resolveObjectPlacementMarker(int x, int z, @Nullable String objectAt) {
        return ObjectPlacementLookup.resolveMarker(this, x, z, objectAt);
    }

    default boolean hasObjectPlacement(String objectKey) {
        return ObjectPlacementLookup.canPlace(this, objectKey);
    }
}
