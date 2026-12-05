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
 */package art.arcane.iris.world.loot;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/**
 * Compares a configured block state with a broken one the way the platform defines block identity.
 */
@FunctionalInterface
public interface BlockStateMatcher {
    /**
     * With {@code exact}, the whole states must be equal; without it, only their blocks.
     */
    boolean matches(NativeBlockState configured, NativeBlockState broken, boolean exact);
}
