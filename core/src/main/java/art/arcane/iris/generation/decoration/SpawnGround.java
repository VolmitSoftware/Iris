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
 */package art.arcane.iris.generation.decoration;

/**
 * What the block an entity would stand in or on is, as far as {@link IrisSurface} cares. Platforms classify
 * their own blocks; each answer is only asked for when the one before it was no.
 */
public interface SpawnGround {
    boolean solid();

    /**
     * A solid block animals spawn on, such as grass, dirt or podzol.
     */
    boolean animalGround();

    boolean lava();

    /**
     * Water, a waterlogged block or an underwater plant.
     */
    boolean water();
}
