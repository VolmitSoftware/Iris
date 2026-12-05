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
 * <p>
 * The same holds for undoing half-finished work: {@link #undoOnFailure} rolls back whatever a step had already
 * acquired when anything at all stops it, then rethrows the original failure unchanged.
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
     * Runs a cleanup {@code step} whose failure has nowhere to go but the log: anything it throws is reported under
     * {@code context}, {@link Error}s included and not rethrown, so the steps after it still run. Returns whether the
     * step completed.
     */
    public static boolean report(String context, CleanupStep step) {
        Throwable failure = run(null, step);
        if (failure == null) {
            return true;
        }
        IrisLogging.reportError(context, failure);
        return false;
    }

    /** {@link #report(String, CleanupStep)} for a step whose failure speaks for itself: it is reported without a context line. */
    public static boolean report(CleanupStep step) {
        Throwable failure = run(null, step);
        if (failure == null) {
            return true;
        }
        IrisLogging.reportError(failure);
        return false;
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

    /**
     * Returns what {@code work} returns. When it throws anything, checked, unchecked or an {@link Error}, {@code undo}
     * runs first, its own failure attached to the original as suppressed, and the original is rethrown unchanged.
     */
    public static <T, X extends Exception> T undoOnFailure(Work<T, X> work, CleanupStep undo) throws X {
        try {
            return work.run();
        } catch (Throwable failure) {
            run(failure, undo);
            throw failure;
        }
    }

    @FunctionalInterface
    public interface Work<T, X extends Exception> {
        T run() throws X;
    }

    @FunctionalInterface
    public interface CleanupStep {
        void run() throws Exception;
    }
}
