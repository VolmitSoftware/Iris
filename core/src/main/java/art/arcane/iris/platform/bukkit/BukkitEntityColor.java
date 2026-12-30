/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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
package art.arcane.iris.platform.bukkit;

import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Wolf;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.material.Colorable;

import java.util.Locale;

/** Spawns what comes in the dye colours: cushions, sheep, shulkers and the collars of pets. */
public final class BukkitEntityColor {
    private static final String CUSHION = "minecraft:cushion";

    private BukkitEntityColor() {
    }

    /** @param dye the colour as the game names it */
    public static Entity spawn(Location at, EntityType type, CreatureSpawnEvent.SpawnReason reason, String dye) {
        // Spigot has no way to dye a cushion that lies already.
        if (type.getKey().toString().equals(CUSHION) && !Colorable.class.isAssignableFrom(type.getEntityClass())) {
            return Bukkit.getEntityFactory().createEntitySnapshot(cushion(at, dye)).createEntity(at);
        }
        Entity entity = BukkitPlatform.spawnEntity(at, type, reason);
        DyeColor color = DyeColor.valueOf(dye.toUpperCase(Locale.ROOT));
        if (entity instanceof Colorable colorable) {
            colorable.setColor(color);
        } else if (entity instanceof Wolf wolf) {
            wolf.setCollarColor(color);
        } else if (entity instanceof Cat cat) {
            cat.setCollarColor(color);
        }
        return entity;
    }

    /** The cushion as the game saves it. It names its block, which has to be near where the cushion lies. */
    private static String cushion(Location at, String dye) {
        return "{id:\"" + CUSHION + "\",color:\"" + dye + "\",Pos:[" + at.getX() + "d," + at.getY() + "d," + at.getZ() + "d],block_pos:[I;"
                + at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ() + "]}";
    }
}
