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

package art.arcane.iris.studio;

import art.arcane.iris.pack.PackDownloadExecution;
import art.arcane.iris.spi.IrisLogging;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Lets one pack download run at a time. Admission closes at shutdown, which then waits for the download in flight
 * to cancel or finish publishing.
 */
public final class PackDownloadAdmission {
    private static final long SHUTDOWN_POLL_SECONDS = 15L;

    private final Object monitor = new Object();
    private PackDownloadExecution activeDownload;
    private boolean admissionOpen;

    public void open() {
        synchronized (monitor) {
            activeDownload = null;
            admissionOpen = true;
        }
    }

    /**
     * Tracks the download that {@code createDownload} makes until it completes. Once shutdown closed admission it
     * runs {@code refuseClosed} instead and never creates the download.
     *
     * @return the admitted download, or empty when admission is closed or {@code createDownload} declined
     */
    public Optional<PackDownloadExecution> admit(
            Runnable refuseClosed,
            Supplier<Optional<PackDownloadExecution>> createDownload
    ) {
        synchronized (monitor) {
            if (!admissionOpen) {
                refuseClosed.run();
                return Optional.empty();
            }
            Optional<PackDownloadExecution> created = createDownload.get();
            created.ifPresent(this::track);
            return created;
        }
    }

    /** Closes admission, cancels the download in flight and waits until it has let go of the pack folder. */
    public void quiesceForShutdown() {
        PackDownloadExecution execution;
        synchronized (monitor) {
            admissionOpen = false;
            execution = activeDownload;
        }
        if (execution == null) {
            return;
        }
        execution.cancel();
        if (awaitCompletion(execution)) {
            Thread.currentThread().interrupt();
        }
    }

    private void track(PackDownloadExecution execution) {
        execution.onCompletion(() -> forgetCompleted(execution));
        activeDownload = execution;
    }

    private void forgetCompleted(PackDownloadExecution execution) {
        synchronized (monitor) {
            if (activeDownload == execution) {
                activeDownload = null;
            }
        }
    }

    /** Returns whether the wait was interrupted. */
    private static boolean awaitCompletion(PackDownloadExecution execution) {
        boolean interrupted = false;
        boolean warned = false;
        while (!execution.isComplete()) {
            try {
                if (!execution.await(SHUTDOWN_POLL_SECONDS, TimeUnit.SECONDS) && !warned) {
                    warned = true;
                    IrisLogging.warn(execution.isPublishing()
                            ? "Waiting for atomic pack publication to finish before Iris shutdown."
                            : "Waiting for the active pack download to cancel before Iris shutdown.");
                }
            } catch (InterruptedException e) {
                interrupted = true;
                execution.cancel();
            }
        }
        return interrupted;
    }
}
