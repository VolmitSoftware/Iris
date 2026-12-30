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

import art.arcane.iris.generation.runtime.MarkerSpot;
import art.arcane.iris.world.entity.EntityColor;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeSpawnedEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

import java.util.List;

/** Colours a spawned entity and lays what does not fall on the block it belongs on. */
public final class EntityLook {
    private EntityLook() {
    }

    /** @param feet the block the entity stands in; {@link EntityColor#SURFACE} asks it and the one below */
    public static void dye(NativeSpawnedEntity spawned, String setting, int feet) {
        Entity entity = spawned.entity();
        String dye = setting == null ? null : EntityColor.of(setting, List.of(block(entity, feet), block(entity, feet - 1)));
        if (dye != null) {
            EntityDye.set(entity, DyeColor.byName(dye, DyeColor.WHITE));
        }
    }

    public static void layOn(NativeSpawnedEntity spawned, int y) {
        Entity entity = spawned.entity();
        BlockPos block = new BlockPos(entity.getBlockX(), y, entity.getBlockZ());
        double surface = MarkerSpot.surface(entity.level().getBlockState(block).getCollisionShape(entity.level(), block).toAabbs()
                .stream().mapToDouble(box -> box.maxY));
        entity.setPos(entity.getX(), y + surface, entity.getZ());
    }

    private static String block(Entity entity, int y) {
        BlockPos block = new BlockPos(entity.getBlockX(), y, entity.getBlockZ());
        return BuiltInRegistries.BLOCK.getKey(entity.level().getBlockState(block).getBlock()).toString();
    }
}
