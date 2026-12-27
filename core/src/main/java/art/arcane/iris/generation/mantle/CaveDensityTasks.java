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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.volmlib.util.parallel.BurstExecutorSupport;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Shares the density of one chunk between the workers of the pool that carves it. */
final class CaveDensityTasks {
    private CaveDensityTasks() {
    }

    /** How many workers could take a part now, or 0 when none is free or this thread is outside the pools. The next call may differ. */
    static int workers() {
        MultiBurst pool = pool();
        return pool != null && pool.canHelp() ? pool.parallelism() : 0;
    }

    /** Runs all parts and throws the first failure once none is running any more. */
    static void run(List<Runnable> work) {
        BurstExecutorSupport.runAll(pool(), work);
    }

    /** The pool of this thread. Planning must not need the generation pool, whose workers may all wait for a plan. */
    private static @Nullable MultiBurst pool() {
        if (MultiBurst.hydrology.ownsCurrentThread()) {
            return MultiBurst.hydrology;
        }
        return MultiBurst.burst.ownsCurrentThread() ? MultiBurst.burst : null;
    }
}
