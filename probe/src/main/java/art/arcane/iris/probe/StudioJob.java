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
package art.arcane.iris.probe;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/**
 * One request of a view of Iris Studio. The view finds the answer as files in its folder.
 */
final class StudioJob {
    static final String RESULT = "preview.bin";

    private final View view;
    private final Consumer<String> progress;
    private final Runnable part;
    private boolean read = true;
    private volatile boolean stopped;
    private volatile Throwable refusal;

    /** {@code part} tells the view that {@link #RESULT} holds a part of the answer. */
    StudioJob(View view, Consumer<String> progress, Runnable part) {
        this.view = view;
        this.progress = progress;
        this.part = part;
    }

    View view() {
        return view;
    }

    synchronized void stop() {
        stopped = true;
        notifyAll();
    }

    /** Announces what was just published, unless the view gave up. */
    synchronized void part() {
        check();
        read = false;
        part.run();
    }

    /** The view is done with the last part. */
    synchronized void read() {
        read = true;
        notifyAll();
    }

    synchronized void awaitRead() throws InterruptedException {
        while (!read) {
            check();
            wait();
        }
        check();
    }

    /** Ends the work on a pack that did not pass its check. */
    synchronized void refuse(Throwable reason) {
        refusal = reason;
        notifyAll();
    }

    /** Why Iris refused the pack, or null. */
    Throwable refusal() {
        return refusal;
    }

    boolean stopped() {
        return stopped || refusal != null;
    }

    void check() {
        if (stopped()) {
            throw new CancellationException("Request stopped");
        }
    }

    void progress(String message) {
        if (!stopped()) {
            progress.accept(message);
        }
    }

    void publish(Answer answer) throws IOException {
        // A stopped request can end after the next one started, and must not touch the answer of that one.
        synchronized (view) {
            check();
            try (DataOutputStream out = view.open(RESULT)) {
                answer.write(out);
            }
        }
    }

    interface Answer {
        void write(DataOutputStream out) throws IOException;
    }

    /** Held while its files are written, because the worlds before and after an edit answer into the same folder. */
    static final class View {
        private final Path folder;

        View(Path folder) {
            this.folder = folder;
        }

        Path file(String name) {
            return folder.resolve(name);
        }

        DataOutputStream open(String name) throws IOException {
            return new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file(name))));
        }
    }
}
