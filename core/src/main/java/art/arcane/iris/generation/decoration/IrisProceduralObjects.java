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

package art.arcane.iris.generation.decoration;

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;
import java.util.Objects;

@Snippet("procedural-objects")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Recipes that a biome or region scatters after the objects in its objects list")
@Data
public class IrisProceduralObjects {
    @ArrayType(min = 1, type = IrisObjectPlacement.class)
    @Description("The placements, each with a recipe from the procedural folder in place, like procedural/rocks/boulder. In a cave, a recipe with a param named room gets the free height there.")
    private KList<IrisObjectPlacement> recipes = new KList<>();
    private final transient AtomicCache<List<IrisObjectPlacement>> surfaceCache = new AtomicCache<>();
    private final transient AtomicCache<List<IrisObjectPlacement>> carvingCache = new AtomicCache<>();

    /** The placements the pack wrote, without the empty entries a list may hold. */
    public List<IrisObjectPlacement> placements() {
        return recipes == null ? List.of() : recipes.stream().filter(Objects::nonNull).toList();
    }

    /** Those that go on the surface. */
    List<IrisObjectPlacement> surface() {
        return surfaceCache.aquire(() -> placements().stream().filter(placement -> placement.getCarvingSupport().supportsSurface()).toList());
    }

    /** Those that go into caves. */
    List<IrisObjectPlacement> carving() {
        return carvingCache.aquire(() -> placements().stream().filter(placement -> placement.getCarvingSupport().supportsCarving()).toList());
    }
}
