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

package art.arcane.iris.studio.bridge;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.studio.view.GuiMarker;
import art.arcane.iris.studio.view.GuiOverlay;
import com.google.gson.Gson;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Server-sent events to every connected studio: {@code players} when a player moves, {@code world} when the world's
 * engine changes (a hotload), {@code usage} with the server's CPU and heap every second, and a comment now and then so
 * a dead connection is noticed. Each studio is written to from a thread of its own, so a studio that stops reading
 * holds up no other; once its backlog fills it is dropped.
 */
final class StudioEvents {
    private static final byte[] KEEP_ALIVE = ": alive\n\n".getBytes(StandardCharsets.UTF_8);
    static final long POLL_INTERVAL_MILLIS = 250L;
    private static final long KEEP_ALIVE_INTERVAL_MILLIS = 10_000L;
    private static final long USAGE_INTERVAL_MILLIS = 1_000L;
    /** About a minute of events at the most a poll sends; a studio further behind than that has stopped reading. */
    static final int LARGEST_BACKLOG = 256;

    private final StudioWorld world;
    private final Gson gson;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** Listeners not yet told the world's state. */
    private final List<Listener> joining = new CopyOnWriteArrayList<>();
    private final AtomicBoolean listenerJoined = new AtomicBoolean();
    private final AtomicBoolean usageWanted = new AtomicBoolean();
    private final AtomicBoolean hotloaded = new AtomicBoolean();
    private List<GuiMarker> lastPlayers;
    private Engine lastEngine;
    private long lastSentMillis;
    private long lastUsageMillis;

    StudioEvents(StudioWorld world, Gson gson) {
        this.world = world;
        this.gson = gson;
    }

    void listen(OutputStream stream) {
        Listener listener = new Listener(stream);
        listeners.add(listener);
        joining.add(listener);
        listenerJoined.set(true);
        usageWanted.set(true);
        listener.start();
    }

    /** The pack was hotloaded; the engine may be the same, its streams are not. */
    void hotloaded() {
        hotloaded.set(true);
    }

    /** Sends what changed since the last poll; called every {@link #POLL_INTERVAL_MILLIS} from one thread. */
    void poll() {
        if (listeners.isEmpty()) {
            return;
        }
        StudioWorld.Session session = world.session();
        Engine engine = session == null ? null : session.engine();
        List<Listener> joined = List.copyOf(joining);
        joining.removeAll(joined);
        if (engine != lastEngine || hotloaded.getAndSet(false)) {
            lastEngine = engine;
            send("world", new WorldChange(engine != null));
        } else {
            greet(joined, engine != null);
        }
        GuiOverlay overlay = session == null ? null : session.overlay(null);
        List<GuiMarker> players = overlay == null ? List.of() : overlay.players();
        if (listenerJoined.getAndSet(false) || !Objects.equals(players, lastPlayers)) {
            lastPlayers = players;
            send("players", players);
        }
        long now = System.currentTimeMillis();
        if (usageWanted.getAndSet(false) || now - lastUsageMillis >= USAGE_INTERVAL_MILLIS) {
            lastUsageMillis = now;
            send("usage", ServerUsage.sample());
        }
        if (now - lastSentMillis > KEEP_ALIVE_INTERVAL_MILLIS) {
            sendToAll(KEEP_ALIVE);
        }
    }

    void closeAll() {
        for (Listener listener : listeners) {
            listener.close();
        }
        listeners.clear();
        joining.clear();
    }

    /**
     * Tells studios that just connected what state the world is in, them alone. A studio takes its first world event as
     * the state it connected to, so without one of its own it would take the next hotload for it and not redraw.
     */
    private void greet(List<Listener> joined, boolean running) {
        if (joined.isEmpty()) {
            return;
        }
        byte[] message = eventOf("world", new WorldChange(running));
        for (Listener listener : joined) {
            queue(listener, message);
        }
    }

    private void send(String event, Object data) {
        sendToAll(eventOf(event, data));
    }

    private byte[] eventOf(String event, Object data) {
        return ("event: " + event + "\ndata: " + gson.toJson(data) + "\n\n").getBytes(StandardCharsets.UTF_8);
    }

    private void sendToAll(byte[] message) {
        lastSentMillis = System.currentTimeMillis();
        for (Listener listener : listeners) {
            queue(listener, message);
        }
    }

    private void queue(Listener listener, byte[] message) {
        if (!listener.offer(message)) {
            drop(listener);
        }
    }

    private void drop(Listener listener) {
        listeners.remove(listener);
        joining.remove(listener);
        listener.close();
    }

    /** One studio's stream and the events waiting for it, written by a thread of its own. */
    private final class Listener {
        private final OutputStream stream;
        private final BlockingQueue<byte[]> backlog = new ArrayBlockingQueue<>(LARGEST_BACKLOG);
        private final AtomicBoolean closed = new AtomicBoolean();
        private Thread writer;

        private Listener(OutputStream stream) {
            this.stream = stream;
        }

        void start() {
            writer = Thread.ofVirtual().name("Iris Studio Events writer").start(this::writeUntilClosed);
        }

        /** @return false when the backlog is full or the stream closed, as the studio stopped reading */
        boolean offer(byte[] message) {
            return !closed.get() && backlog.offer(message);
        }

        void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            if (writer != null) {
                writer.interrupt();
            }
            // Closing ends the response with a last chunk, which blocks as a write would on a studio that stopped reading.
            Thread.ofVirtual().name("Iris Studio Events closer").start(this::closeStream);
        }

        private void closeStream() {
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }

        private void writeUntilClosed() {
            try {
                while (!closed.get()) {
                    byte[] message = backlog.take();
                    stream.write(message);
                    stream.flush();
                }
            } catch (IOException | InterruptedException gone) {
                drop(this);
            }
        }
    }

    /** @param running whether the world has an engine again; the studio redraws either way */
    private record WorldChange(boolean running) {
    }
}
