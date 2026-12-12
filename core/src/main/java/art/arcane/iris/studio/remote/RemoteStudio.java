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

package art.arcane.iris.studio.remote;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.editor.EditorIdentity;
import art.arcane.volmlib.util.editor.EditorListener;
import art.arcane.volmlib.util.editor.EditorLog;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.ListenerSettings;
import art.arcane.volmlib.util.editor.PairingCode;
import art.arcane.volmlib.util.editor.relay.EditorRelayClient;
import art.arcane.volmlib.util.editor.relay.RelaySettings;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lets studio apps on other machines pair with this server and reach its studio worlds, over the relay, the listener
 * or both. Off unless {@code studio.remoteEnabled} is set; changed settings apply on the next start.
 */
public final class RemoteStudio {
    private static final String DATA_FOLDER = "studio-remote";
    private static final Duration TOKEN_LIFETIME = Duration.ofDays(30);
    private static final int LABEL_CHARACTERS = 64;
    private static final int LISTENER_CONNECTIONS = 32;
    private static final int REQUEST_BODY_BYTES = 4 * 1024 * 1024;
    private static final int RELAY_RECONNECT_MIN_SECONDS = 1;
    private static final int RELAY_RECONNECT_MAX_SECONDS = 60;
    private static final int RELAY_FRAME_BYTES = 1024 * 1024;
    private static final int RELAY_CONCURRENT_REQUESTS = 32;
    private static final EditorLog LOG = EditorLog.of(line -> IrisLogging.info("%s", line), line -> IrisLogging.warn("%s", line));

    private static Running running;

    private RemoteStudio() {
    }

    public static synchronized void start() {
        if (running != null) {
            return;
        }
        RemoteStudioSettings settings = RemoteStudioSettings.current();
        if (!settings.enabled()) {
            return;
        }
        try {
            running = Running.start(IrisPlatforms.get().dataFolder(DATA_FOLDER).toPath(), settings);
        } catch (IOException | RuntimeException failure) {
            IrisLogging.warn("Remote studio could not start: %s", reason(failure));
        }
    }

    public static synchronized void stop() {
        if (running == null) {
            return;
        }
        running.close();
        running = null;
    }

    public static synchronized boolean isRunning() {
        return running != null;
    }

    /** A pairing code good for one app within ten minutes. */
    public static synchronized PendingPairing pair(String label, Optional<UUID> admin) {
        if (running == null) {
            throw new IllegalStateException("remote studio is off");
        }
        return running.pair(label, admin);
    }

    /** Revokes every paired app's token; the number revoked. */
    public static synchronized int unpairAll() throws IOException {
        if (running == null) {
            throw new IllegalStateException("remote studio is off");
        }
        return running.tokens().revoke("all").size();
    }

    private static String reason(Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    public record PendingPairing(String code, Instant expires) {
    }

    private record Running(RemoteStudioSettings settings, EditorIdentity identity, EditorTokens<String> tokens,
                           Optional<EditorListener> listener, Optional<EditorRelayClient> relay) {
        static Running start(Path folder, RemoteStudioSettings settings) throws IOException {
            EditorIdentity identity = EditorIdentity.loadOrCreate(folder.resolve(StudioLink.IDENTITY_FILE), StudioLink.IDENTITY_FILE, StudioLink.DURABLE_WRITE);
            EditorTokens<String> tokens = new EditorTokens<>(StudioLink.PRODUCT, folder.resolve(StudioLink.TOKENS_FILE), StudioLink.TOKENS_FILE,
                    new StudioTokenFormat(), StudioLink.DURABLE_WRITE, Clock.systemUTC(), line -> IrisLogging.warn("%s", line));
            RemoteGateway gateway = new RemoteGateway(identity, tokens);
            Optional<EditorListener> listener = startListener(folder, settings, gateway);
            Optional<EditorRelayClient> relay = startRelay(settings, identity, gateway);
            if (listener.isEmpty() && relay.isEmpty()) {
                throw new IOException("neither the listener nor the relay is available");
            }
            IrisLogging.info("Remote studio is on as %s; pair an app with /iris studio pair", identity.fingerprint());
            return new Running(settings, identity, tokens, listener, relay);
        }

        private static Optional<EditorListener> startListener(Path folder, RemoteStudioSettings settings, RemoteGateway gateway) {
            ListenerSettings listenerSettings = new ListenerSettings(settings.listenAddress(), settings.port(), "", "", LISTENER_CONNECTIONS, List.of(),
                    REQUEST_BODY_BYTES, "", 0);
            EditorListener listener = new EditorListener(StudioLink.PRODUCT, listenerSettings, folder, gateway, line -> IrisLogging.info("%s", line));
            try {
                listener.start();
                IrisLogging.info("Remote studio %s", listener.describe());
                return Optional.of(listener);
            } catch (IOException | RuntimeException failure) {
                IrisLogging.warn("Remote studio listener on %s:%d did not start: %s", settings.listenAddress(), settings.port(), reason(failure));
                listener.close();
                return Optional.empty();
            }
        }

        private static Optional<EditorRelayClient> startRelay(RemoteStudioSettings settings, EditorIdentity identity, RemoteGateway gateway) {
            if (!settings.usesRelay()) {
                return Optional.empty();
            }
            RelaySettings relaySettings = new RelaySettings(true, settings.relayUrl(), RELAY_RECONNECT_MIN_SECONDS, RELAY_RECONNECT_MAX_SECONDS,
                    RELAY_FRAME_BYTES, RELAY_CONCURRENT_REQUESTS);
            EditorRelayClient relay = new EditorRelayClient(StudioLink.PRODUCT, relaySettings, identity, gateway, LOG);
            relay.start();
            IrisLogging.info("Remote studio relay connecting to %s", settings.relayUrl());
            return Optional.of(relay);
        }

        PendingPairing pair(String label, Optional<UUID> admin) {
            String shownLabel = label.isBlank() ? "studio" : label.length() > LABEL_CHARACTERS ? label.substring(0, LABEL_CHARACTERS) : label;
            EditorTokens.Pairing<String> pairing = tokens.pair(new EditorTokens.Grant<>(shownLabel, admin, List.of(StudioLink.STUDIO_SCOPE), List.of(), TOKEN_LIFETIME));
            Optional<String> directUrl = listener.map(started -> settings.directUrl(started.port()));
            Optional<String> relayUrl = relay.map(started -> settings.relayUrl());
            PairingCode code = new PairingCode(StudioLink.PRODUCT, directUrl, relayUrl, identity.fingerprint(), identity.serverKey(),
                    pairing.tokenId(), pairing.secret(), pairing.expires(), Optional.of(shownLabel), Optional.empty());
            return new PendingPairing(code.encode(), pairing.expires());
        }

        void close() {
            relay.ifPresent(EditorRelayClient::close);
            listener.ifPresent(EditorListener::close);
        }
    }
}
