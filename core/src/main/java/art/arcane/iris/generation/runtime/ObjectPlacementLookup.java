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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedObject;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.volmlib.util.collection.KList;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Answers which pack placement an object marker in the mantle came from, and whether a pack can place an object at
 * all. Placements are looked up in the structure that placed the object, then the region, then the true biome.
 */
final class ObjectPlacementLookup {
    private static final String PROCEDURAL_OBJECT_PREFIX = "procedural/";
    private static final String OBJECT_FILE_EXTENSION = ".iob";

    private ObjectPlacementLookup() {
    }

    static PlacedObject resolveMarker(EngineObjectPlacements engine, int x, int z, @Nullable String objectAt) {
        if (objectAt == null || objectAt.isEmpty()) {
            return null;
        }

        StructurePlacementMarker.Decoded marker = StructurePlacementMarker.decode(objectAt);
        if (marker == null) {
            return null;
        }
        String object = marker.objectKey();
        if (object.startsWith(PROCEDURAL_OBJECT_PREFIX)) {
            return null;
        }
        if (marker.structureAware()) {
            return structurePlacement(engine.getData(), marker, object, x, z);
        }
        return regionOrBiomePlacement(engine, object, marker.placementId(), x, z);
    }

    private static PlacedObject structurePlacement(
            IrisData data,
            StructurePlacementMarker.Decoded marker,
            String object,
            int x,
            int z
    ) {
        IrisObject placedObject = data.getObjectLoader().load(object);
        IrisStructure structure = data.load(IrisStructure.class, marker.structureKey(), false);
        IrisObjectPlacement placement = placedObject == null || structure == null
                ? null
                : structure.createLootPlacement(object);
        return new PlacedObject(placement, placedObject, marker.placementId(), x, z);
    }

    private static PlacedObject regionOrBiomePlacement(EngineObjectPlacements engine, String object, int id, int x, int z) {
        IrisRegion region = engine.getComplex().getRegionStream().get(x, z);

        for (IrisObjectPlacement i : region.getObjects()) {
            if (i.compatPlace(engine.getData()).contains(object)) {
                return new PlacedObject(i, engine.getData().getObjectLoader().load(object), id, x, z);
            }
        }

        IrisBiome biome = engine.getComplex().getTrueBiomeStream().get(x, z);

        for (IrisObjectPlacement i : biome.getObjects()) {
            if (i.compatPlace(engine.getData()).contains(object)) {
                return new PlacedObject(i, engine.getData().getObjectLoader().load(object), id, x, z);
            }
        }

        return new PlacedObject(null, engine.getData().getObjectLoader().load(object), id, x, z);
    }

    static boolean canPlace(EngineObjectPlacements engine, String objectKey) {
        String normalizedObjectKey = normalizeObjectPlacementKey(objectKey);
        if (normalizedObjectKey.isBlank()) {
            return false;
        }

        IrisData data = engine.getData();
        Set<String> biomeKeys = engine.getDimension().getReachableBiomes(engine).stream()
                .filter((i) -> containsObjectPlacement(i.getObjects(), normalizedObjectKey, data))
                .map(IrisRegistrant::getLoadKey)
                .collect(Collectors.toSet());
        Set<String> regionKeys = engine.getDimension().getAllRegions(engine).stream()
                .filter((i) -> i.getAllBiomeIds(engine.getDimension(), engine).stream().anyMatch(biomeKeys::contains)
                        || containsObjectPlacement(i.getObjects(), normalizedObjectKey, data))
                .map(IrisRegistrant::getLoadKey)
                .collect(Collectors.toSet());
        return !regionKeys.isEmpty();
    }

    private static boolean containsObjectPlacement(KList<IrisObjectPlacement> placements, String normalizedObjectKey, IrisData data) {
        if (placements == null || placements.isEmpty() || normalizedObjectKey.isBlank()) {
            return false;
        }

        for (IrisObjectPlacement placement : placements) {
            if (placement == null || placement.getPlace() == null || placement.getPlace().isEmpty()) {
                continue;
            }

            for (String placedObject : placement.compatPlace(data)) {
                String normalizedPlacedObject = normalizeObjectPlacementKey(placedObject);
                if (!normalizedPlacedObject.isBlank() && normalizedPlacedObject.equals(normalizedObjectKey)) {
                    return true;
                }
            }
        }

        return false;
    }

    private static String normalizeObjectPlacementKey(String objectKey) {
        if (objectKey == null) {
            return "";
        }

        String normalized = objectKey.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith(OBJECT_FILE_EXTENSION)) {
            normalized = normalized.substring(0, normalized.length() - OBJECT_FILE_EXTENSION.length());
        }
        return normalized.toLowerCase(Locale.ROOT);
    }
}
