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

package art.arcane.iris.generation.decoration;

import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** A biome or region. It places from two lists, its objects and the recipes it scatters. */
public interface ObjectHost {
    KList<IrisObjectPlacement> getObjects();

    KList<IrisObjectPlacement> getSurfaceObjects();

    KList<IrisObjectPlacement> getCarvingObjects();

    IrisProceduralObjects getProceduralObjects();

    default List<IrisObjectPlacement> getSurfaceRecipes() {
        IrisProceduralObjects recipes = getProceduralObjects();
        return recipes == null ? List.of() : recipes.surface();
    }

    default List<IrisObjectPlacement> getCarvingRecipes() {
        IrisProceduralObjects recipes = getProceduralObjects();
        return recipes == null ? List.of() : recipes.carving();
    }

    /** Everything in both lists, the objects first, without the empty entries a pack may hold. */
    default List<IrisObjectPlacement> placements() {
        KList<IrisObjectPlacement> objects = getObjects();
        IrisProceduralObjects recipes = getProceduralObjects();
        return Stream.concat(objects == null ? Stream.empty() : objects.stream().filter(Objects::nonNull),
                recipes == null ? Stream.empty() : recipes.placements().stream()).toList();
    }
}
