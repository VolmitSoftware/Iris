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
package art.arcane.iris.world.runtime;

import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

/**
 * The world runtime work that world creation and the studio ask of the server: entry points, chunk loads, safe
 * entries, teleports and studio world rules.
 */
public interface WorldRuntimeControl {
    Location resolveEntryAnchor(World world);

    Location resolveGeneratorEntryAnchor(World world, PlatformChunkGenerator provider);

    CompletableFuture<Chunk> requestChunkAsync(World world, int chunkX, int chunkZ, boolean generate);

    CompletableFuture<Location> resolveSafeEntry(World world, Location source);

    CompletableFuture<Boolean> teleport(Player player, Location location);

    CompletableFuture<Boolean> teleportInMode(Player player, Location location, GameMode gameMode);

    boolean applyStudioWorldRules(World world);

    void prepareGenerator(World world);
}
