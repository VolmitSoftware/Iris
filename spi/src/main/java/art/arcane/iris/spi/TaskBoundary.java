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

package art.arcane.iris.spi;

/**
 * The outermost frame of work whose failure would otherwise vanish: a task handed to an executor, scheduler or
 * burst pool, an event handler, one pass of a tick loop. Anything the task throws is reported under a context
 * line and the caller carries on, except a {@link VirtualMachineError}: it is reported and then rethrown,
 * because a JVM that ran out of memory or stack cannot be trusted to carry on as if nothing happened.
 * <p>
 * Code below a boundary catches what it expects and lets everything else reach the boundary.
 */
public final class TaskBoundary {
    private TaskBoundary() {
    }

    /**
     * Runs {@code task}, reporting any failure under {@code context}. Returns whether the task completed.
     */
    public static boolean run(String context, Runnable task) {
        try {
            task.run();
            return true;
        } catch (Throwable failure) {
            report(context, failure);
            return false;
        }
    }

    /**
     * {@code task} wrapped in {@link #run(String, Runnable)}, for handing to an executor or scheduler.
     */
    public static Runnable guard(String context, Runnable task) {
        return () -> run(context, task);
    }

    /**
     * Reports a failure caught at a boundary that needs its own catch, such as one that also restores state,
     * and rethrows it when it is a {@link VirtualMachineError}.
     */
    public static void report(String context, Throwable failure) {
        IrisLogging.reportError(context, failure);
        if (failure instanceof VirtualMachineError fatal) {
            throw fatal;
        }
    }
}
