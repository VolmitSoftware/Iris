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
package art.arcane.iris.modded.look;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

import java.util.List;

/** Dyes an entity through its data components. */
final class EntityDye {
    private static final List<String> COLORS = List.of("cushion/color", "sheep/color", "shulker/color", "wolf/collar", "cat/collar");

    private EntityDye() {
    }

    @SuppressWarnings("unchecked")
    static void set(Entity entity, DyeColor color) {
        for (String name : COLORS) {
            Identifier id = Identifier.withDefaultNamespace(name);
            if (!BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(id)) {
                continue;
            }
            DataComponentType<DyeColor> type = (DataComponentType<DyeColor>) BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(id);
            entity.setComponent(type, color);
        }
    }
}
