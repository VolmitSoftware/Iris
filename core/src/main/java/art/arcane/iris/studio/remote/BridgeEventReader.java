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
import com.google.gson.JsonParser;

/** Turns a bridge's server-sent events, read line by line, into the editor link's {@code event} messages. */
final class BridgeEventReader {
    private static final String NAME_FIELD = "event: ";
    private static final String DATA_FIELD = "data: ";
    private static final String UNNAMED = "message";

    private final EditorEventSink sink;
    private final StringBuilder data = new StringBuilder();
    private String name = UNNAMED;

    BridgeEventReader(EditorEventSink sink) {
        this.sink = sink;
    }

    void line(String line) {
        if (line.isEmpty()) {
            dispatch();
            return;
        }
        if (line.startsWith(NAME_FIELD)) {
            name = line.substring(NAME_FIELD.length());
        } else if (line.startsWith(DATA_FIELD)) {
            data.append(line, DATA_FIELD.length(), line.length());
        }
    }

    private void dispatch() {
        if (!data.isEmpty()) {
            JsonObject event = new JsonObject();
            event.addProperty("type", "event");
            event.addProperty("name", name);
            event.add("data", JsonParser.parseString(data.toString()));
            sink.send(event);
        }
        name = UNNAMED;
        data.setLength(0);
    }
}
