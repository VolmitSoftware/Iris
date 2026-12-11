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

import art.arcane.volmlib.util.editor.transport.EditorEventSink;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class BridgeEventReaderTest {
    @Test
    public void eachServerSentEventBecomesOneNamedMessage() {
        List<JsonObject> sent = new ArrayList<>();
        BridgeEventReader reader = new BridgeEventReader(collecting(sent));

        for (String line : List.of("event: world", "data: {\"running\":true}", "", "event: players", "data: []", "", "")) {
            reader.line(line);
        }

        assertEquals(2, sent.size());
        assertEquals("world", sent.get(0).get("name").getAsString());
        assertEquals(true, sent.get(0).getAsJsonObject("data").get("running").getAsBoolean());
        assertEquals("players", sent.get(1).get("name").getAsString());
        assertEquals("event", sent.get(1).get("type").getAsString());
    }

    private static EditorEventSink collecting(List<JsonObject> sent) {
        return new EditorEventSink() {
            @Override
            public boolean send(JsonObject event) {
                return sent.add(event);
            }

            @Override
            public void close() {
            }
        };
    }
}
