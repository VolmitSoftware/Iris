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

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class StudioBridgeTokensTest {
    private static final int UNAUTHORIZED = 401;

    private final HttpClient http = HttpClient.newHttpClient();
    private StudioBridge bridge;

    @Before
    public void startBridge() throws IOException {
        bridge = StudioBridge.start(new StudioWorld("tokens", () -> null));
    }

    @After
    public void closeBridge() {
        bridge.close();
    }

    @Test
    public void eachOpenerGetsATokenOfTheirOwn() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertNotEquals(bridge.token(first), bridge.token(second));
        assertNotEquals(bridge.token(first), bridge.token(null));
        assertEquals(bridge.token(first), bridge.token(first));
        assertTrue(bridge.link(first).endsWith("?token=" + bridge.token(first)));
    }

    @Test
    public void everyOpenersTokenIsAcceptedAndNoOther() throws Exception {
        String first = bridge.token(UUID.randomUUID());
        String console = bridge.token(null);

        assertNotEquals(UNAUTHORIZED, statusWith(first));
        assertNotEquals(UNAUTHORIZED, statusWith(console));
        assertEquals(UNAUTHORIZED, statusWith("not-" + first));
    }

    private int statusWith(String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + bridge.port() + "/v1/world"))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
