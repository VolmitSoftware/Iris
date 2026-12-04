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
 * Collects the failures of a cleanup or rollback whose every step has to run even when an earlier one fails.
 * The first failure is kept and each later one is attached to it as suppressed, so the caller rethrows one
 * throwable and loses nothing. Errors are collected as well: a step skipped because an earlier one ran out of
 * stack would leak the lock, lease or file it was there to release.
 */
public final class CleanupFailures {
    private CleanupFailures() {
    }

    /**
     * Runs {@code step} and returns {@code failure} with whatever the step threw appended to it.
     */
    public static Throwable run(Throwable failure, CleanupStep step) {
        try {
            step.run();
        } catch (Throwable stepFailure) {
            return append(failure, stepFailure);
        }
        return failure;
    }

    /**
     * {@code added} attached to {@code failure} as suppressed, or {@code added} itself when there is no earlier
     * failure. A null or repeated {@code added} leaves {@code failure} unchanged.
     */
    public static Throwable append(Throwable failure, Throwable added) {
        if (added == null) {
            return failure;
        }
        if (failure == null) {
            return added;
        }
        if (failure != added) {
            failure.addSuppressed(added);
        }
        return failure;
    }

    @FunctionalInterface
    public interface CleanupStep {
        void run() throws Exception;
    }
}
