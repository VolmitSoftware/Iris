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

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

import java.util.List;

/** Dyes an entity through its saved data. This version keeps no components on entities. */
final class EntityDye {
    private EntityDye() {
    }

    static void set(Entity entity, DyeColor color) {
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        for (String name : List.of("Color", "CollarColor")) {
            if (saved.contains(name)) {
                saved.putByte(name, (byte) color.getId());
            }
        }
        entity.load(saved);
    }
}
