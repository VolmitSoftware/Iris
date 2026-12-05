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

package art.arcane.iris.world.entity;

import art.arcane.iris.generation.decoration.IrisSurface;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.math.Rarity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Objects;

@Snippet("entity-spawn")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Represents an entity spawn during initial chunk generation")
@Data
public class IrisEntitySpawn implements Rarity {
    private final transient AtomicCache<IrisEntity> ent = new AtomicCache<>();
    @RegistryListResource(IrisEntity.class)
    @Required
    @Description("The entity")
    private String entity = "";
    @MinNumber(1)
    @Description("The 1 in RARITY chance for this entity to spawn")
    private int rarity = 1;
    @MinNumber(1)
    @Description("The minumum of this entity to spawn")
    private int minSpawns = 1;
    @MinNumber(1)
    @Description("The max of this entity to spawn")
    private int maxSpawns = 1;

    public static Integer selectSurfaceSpawnY(IrisSpawnGroup group, IrisSurface surface,
                                             int floor, int top, RNG rng) {
        if (group == IrisSpawnGroup.CAVE) {
            return null;
        }
        if (group == IrisSpawnGroup.NORMAL && !surface.isFluid()) {
            return top + 1;
        }
        return top > floor ? LootResolver.inclusive(rng, floor + 1, top) : null;
    }

    public IrisEntity getRealEntity(Engine g) {
        return ent.aquire(() -> resolveEntity(g.getData()));
    }

    /** The referenced entity, or null when it does not load or the version-content gate excluded it. */
    IrisEntity resolveEntity(IrisData data) {
        if (data == null || data.getEntityLoader() == null) {
            return null;
        }

        IrisEntity entity = data.getEntityLoader().load(getEntity());
        return entity == null || entity.isCompatExcluded() ? null : entity;
    }

    public record SpawnContext(IrisSpawner spawner, IrisMarker marker, boolean initial) {
        public SpawnContext {
            Objects.requireNonNull(spawner, "spawner");
        }
    }
}
