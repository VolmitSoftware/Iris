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
 * Schedules through a plain {@link PlatformScheduler}, which accepts work for as long as its platform is bound, has
 * no regions and cannot tell its own thread apart, so {@link #isServerThread()} answers false and callers hop.
 */
final class PlatformSchedulerBackend implements SchedulingBackend {
    private final PlatformScheduler scheduler;

    PlatformSchedulerBackend(PlatformScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public boolean acceptsTasks() {
        return true;
    }

    @Override
    public boolean isRegionized() {
        return false;
    }

    @Override
    public boolean isServerThread() {
        return false;
    }

    @Override
    public void runOnServerThread(Runnable task) {
        scheduler.global(task);
    }

    @Override
    public boolean runOnServerThreadLater(Runnable task, int delayTicks) {
        scheduler.laterGlobal(task, delayTicks);
        return true;
    }

    @Override
    public boolean runGlobal(Runnable task) {
        scheduler.global(task);
        return true;
    }

    @Override
    public boolean runOnPlatformPool(Runnable task, int delayTicks) {
        if (delayTicks <= 0) {
            scheduler.async(task);
        } else {
            scheduler.laterGlobal(() -> scheduler.async(task), delayTicks);
        }
        return true;
    }

    @Override
    public void cancelPlatformTasks() {
    }
}
