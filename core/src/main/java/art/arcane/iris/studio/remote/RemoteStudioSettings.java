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

import art.arcane.iris.configuration.IrisSettings;

/**
 * Where paired studio apps reach the server: the relay at {@code relayUrl}, and the listener on
 * {@code listenAddress:port}, which apps elsewhere reach at {@code advertisedUrl} through a TLS proxy or an SSH tunnel.
 */
record RemoteStudioSettings(boolean enabled, String relayUrl, String listenAddress, int port, String advertisedUrl) {
    static RemoteStudioSettings current() {
        IrisSettings.IrisSettingsStudio studio = IrisSettings.get().getStudio();
        return new RemoteStudioSettings(studio.isRemoteEnabled(), studio.getRemoteRelayUrl().strip(), studio.getRemoteListenAddress().strip(),
                studio.getRemotePort(), studio.getRemoteAdvertisedUrl().strip());
    }

    boolean usesRelay() {
        return !relayUrl.isEmpty();
    }

    /** The listener as an app on another machine names it; plain HTTP only works through a tunnel to the loopback port. */
    String directUrl(int boundPort) {
        return advertisedUrl.isEmpty() ? "http://127.0.0.1:" + boundPort : advertisedUrl;
    }
}
