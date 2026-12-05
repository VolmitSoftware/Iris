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

import art.arcane.iris.spi.PlatformScheduler;

/**
 * The server-thread and platform-pool hops of a platform whose scheduler can do more than {@link PlatformScheduler}
 * describes: it can stop accepting work while the process keeps running, split the server thread into regions, or
 * tell its own threads apart. {@link Scheduling} uses it when the bound platform's scheduler implements it, and asks
 * {@link #acceptsTasks()} before handing it any work. Delays are in server ticks.
 */
public interface SchedulingBackend {
    boolean acceptsTasks();

    boolean isRegionized();

    boolean isServerThread();

    void runOnServerThread(Runnable task);

    /**
     * @return false when the platform could not delay the task, so the caller waits out the delay itself
     */
    boolean runOnServerThreadLater(Runnable task, int delayTicks);

    /**
     * Runs {@code task} at once when the caller already is on the server thread.
     *
     * @return false when the task could not be handed on
     */
    boolean runGlobal(Runnable task);

    /**
     * Runs {@code task} on the platform's own pool off the server thread.
     *
     * @return false when the pool refused the task, so the caller runs it on the shared worker pool instead
     */
    boolean runOnPlatformPool(Runnable task, int delayTicks);

    void cancelPlatformTasks();
}
