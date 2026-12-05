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

package art.arcane.iris.world.task;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.concurrent.CompletableFuture;

/**
 * A {@link TaskScheduler} that also routes work to the thread owning an entity or a chunk, which is that entity's or
 * chunk's region thread on Folia and the server thread elsewhere.
 * <p>
 * Each {@code run*} method answers whether the task was handed on; it may already have run inline when the caller
 * owns the target.
 */
public interface RegionScheduler extends TaskScheduler {
    boolean isFolia();

    boolean isOwnedByCurrentRegion(Entity entity);

    boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ);

    boolean runEntity(Entity entity, Runnable task);

    boolean runEntity(Entity entity, Runnable task, int delayTicks);

    /**
     * Runs {@code task} for {@code entity}, or {@code retired} instead once the entity is no longer valid.
     */
    boolean runEntity(Entity entity, Runnable task, int delayTicks, Runnable retired);

    boolean runRegion(World world, int chunkX, int chunkZ, Runnable task);

    boolean runRegion(World world, int chunkX, int chunkZ, Runnable task, int delayTicks);

    /**
     * Never returns null; the future completes once the task has run, exceptionally if it throws or cannot be
     * scheduled.
     */
    CompletableFuture<Void> completeInRegion(World world, int chunkX, int chunkZ, Runnable task);

    boolean runAt(Location location, Runnable task);

    boolean runAt(Location location, Runnable task, int delayTicks);

    boolean runGlobal(Runnable task);
}
