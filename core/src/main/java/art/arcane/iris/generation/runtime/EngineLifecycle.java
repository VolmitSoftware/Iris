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

package art.arcane.iris.generation.runtime;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The lifecycle phase of one {@link IrisEngine} together with the admission switches that must move with it:
 * every transition back to running opens a fresh generation session and background admission, and every stop
 * closes background admission, so no caller can change the phase without the gates that guard it.
 */
final class EngineLifecycle {
    private final Object lock = new Object();
    private final GenerationSessionManager sessions;
    private final EngineBackgroundTasks backgroundTasks;
    private final AtomicBoolean closing = new AtomicBoolean(true);
    private volatile State state = State.INITIALIZING;
    private volatile boolean closed;

    EngineLifecycle(GenerationSessionManager sessions, EngineBackgroundTasks backgroundTasks) {
        this.sessions = sessions;
        this.backgroundTasks = backgroundTasks;
    }

    Object lock() {
        return lock;
    }

    State state() {
        return state;
    }

    boolean isClosed() {
        return closed;
    }

    boolean isClosing() {
        return closing.get();
    }

    boolean isStopped() {
        return closing.get() || closed;
    }

    boolean isRunning() {
        return !closed && !closing.get() && state == State.RUNNING;
    }

    boolean isHotloading() {
        return state == State.HOTLOADING;
    }

    boolean isServing() {
        return state == State.RUNNING || state == State.HOTLOADING;
    }

    boolean hasFailed() {
        return state == State.FAILED;
    }

    boolean isShuttingDown() {
        State current = state;
        return closed || current == State.CLOSING || current == State.CLOSED || current == State.FAILED;
    }

    String describe() {
        return state.name().toLowerCase(Locale.ROOT);
    }

    void beginHotload() {
        state = State.HOTLOADING;
    }

    void suspendAdmission() {
        closing.set(true);
        backgroundTasks.closeBackgroundTaskAdmission();
    }

    void resume() {
        sessions.activateNextSession();
        state = State.RUNNING;
        closing.set(false);
        backgroundTasks.openBackgroundTaskAdmission();
    }

    void recoverFromFailedTransition() {
        if (sessions.activeLeases() == 0) {
            resume();
            return;
        }
        state = State.FAILED;
    }

    void fail() {
        state = State.FAILED;
    }

    void halt() {
        state = State.FAILED;
        suspendAdmission();
    }

    boolean beginShutdown() {
        synchronized (lock) {
            if (closed) {
                return false;
            }
            state = State.CLOSING;
            closing.set(true);
            return true;
        }
    }

    void markClosed() {
        synchronized (lock) {
            closed = true;
            state = State.CLOSED;
        }
    }

    void abandonConstruction() {
        suspendAdmission();
        state = State.FAILED;
    }

    void markReleasedAfterFailedConstruction() {
        closed = true;
    }

    enum State {
        INITIALIZING,
        RUNNING,
        HOTLOADING,
        CLOSING,
        CLOSED,
        FAILED
    }
}
