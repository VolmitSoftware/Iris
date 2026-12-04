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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.decoration.IrisProceduralPlacement;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;

/**
 * Whether any placement a dimension can reach declares allowed or forbidden collisions. Only then do source chunks
 * need to replay their predecessors, so collisions resolve the same way whichever chunk generates first.
 */
final class ObjectCollisionRules {
    private ObjectCollisionRules() {
    }

    static boolean declaredIn(IrisDimension dimension, DataProvider dataProvider) {
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null && (declaredIn(region.getObjects())
                    || declaredIn(region.getProceduralObjects()))) {
                return true;
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null && (declaredIn(biome.getObjects())
                    || declaredIn(biome.getProceduralObjects()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaredIn(KList<IrisObjectPlacement> placements) {
        if (placements == null) {
            return false;
        }
        for (IrisObjectPlacement placement : placements) {
            if (declaredIn(placement)) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaredIn(IrisObjectPlacement placement) {
        return placement != null && (!placement.getAllowedCollisions().isEmpty()
                || !placement.getForbiddenCollisions().isEmpty());
    }

    private static boolean declaredIn(IrisProceduralObjects proceduralObjects) {
        if (proceduralObjects == null || proceduralObjects.isEmpty()) {
            return false;
        }
        for (IrisProceduralPlacement placement : proceduralObjects.getAllPlacements()) {
            if (placement != null && declaredIn(placement.asPlacement())) {
                return true;
            }
        }
        return false;
    }
}
