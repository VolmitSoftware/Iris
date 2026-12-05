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

import art.arcane.volmlib.util.documentation.Description;

@Description("The type of surface entities should spawn on")
public enum IrisSurface {

    @Description("Land surfaces")
    LAND,

    @Description("Any surfaces animals can spawn on, such as dirt, grass and podzol")
    ANIMAL,

    @Description("Within the water")
    WATER,

    @Description("On land or on water")
    OVERWORLD,

    @Description("Within lava")
    LAVA;

    public boolean isFluid() {
        return this == WATER || this == LAVA;
    }

    public boolean accepts(SpawnGround ground) {
        if (ground.solid()) {
            return this == LAND || this == OVERWORLD || (this == ANIMAL && ground.animalGround());
        }
        if (ground.lava()) {
            return this == LAVA;
        }
        if (ground.water()) {
            return this == WATER || this == OVERWORLD;
        }
        return false;
    }
}
