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

import art.arcane.volmlib.util.editor.EditorTokens;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The layout of the token file: each paired app's token hash, expiry and last use, and the tokens that ended. */
final class StudioTokenFormat implements EditorTokens.Format<String> {
    private static final int SCHEMA_VERSION = 1;

    @Override
    public EditorTokens.Stored<String> decode(String json) throws IOException {
        try {
            JsonObject saved = JsonParser.parseString(json).getAsJsonObject();
            List<EditorTokens.Token<String>> tokens = new ArrayList<>();
            for (JsonElement element : saved.getAsJsonArray("tokens")) {
                tokens.add(token(element.getAsJsonObject()));
            }
            List<EditorTokens.Ended> ended = new ArrayList<>();
            for (JsonElement element : saved.getAsJsonArray("ended")) {
                JsonObject entry = element.getAsJsonObject();
                ended.add(new EditorTokens.Ended(entry.get("id").getAsString(), Instant.parse(entry.get("expires").getAsString()), entry.get("expired").getAsBoolean()));
            }
            return new EditorTokens.Stored<>(tokens, ended);
        } catch (RuntimeException damaged) {
            throw new IOException("the token file is not a token list: " + damaged.getMessage(), damaged);
        }
    }

    @Override
    public String encode(EditorTokens.Stored<String> stored) {
        JsonObject saved = new JsonObject();
        saved.addProperty("schemaVersion", SCHEMA_VERSION);
        JsonArray tokens = new JsonArray();
        stored.tokens().forEach(token -> tokens.add(entry(token)));
        saved.add("tokens", tokens);
        JsonArray ended = new JsonArray();
        for (EditorTokens.Ended end : stored.ended()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", end.id());
            entry.addProperty("expires", end.expires().toString());
            entry.addProperty("expired", end.expired());
            ended.add(entry);
        }
        saved.add("ended", ended);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(saved) + "\n";
    }

    private static EditorTokens.Token<String> token(JsonObject entry) {
        List<String> scopes = new ArrayList<>();
        entry.getAsJsonArray("scopes").forEach(scope -> scopes.add(scope.getAsString()));
        Instant created = Instant.parse(entry.get("created").getAsString());
        return new EditorTokens.Token<>(entry.get("id").getAsString(), entry.get("hash").getAsString(), entry.get("label").getAsString(),
                optional(entry, "admin").map(UUID::fromString), scopes, List.of(), created, Instant.parse(entry.get("expires").getAsString()),
                Duration.ofSeconds(entry.get("lifetimeSeconds").getAsLong()), optional(entry, "lastUsed").map(Instant::parse),
                entry.get("counter").getAsLong(), optional(entry, "client"), optional(entry, "adminChecked").map(Instant::parse).orElse(created));
    }

    private static JsonObject entry(EditorTokens.Token<String> token) {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", token.id());
        entry.addProperty("hash", token.hash());
        entry.addProperty("label", token.label());
        token.admin().ifPresent(admin -> entry.addProperty("admin", admin.toString()));
        JsonArray scopes = new JsonArray();
        token.scopes().forEach(scopes::add);
        entry.add("scopes", scopes);
        entry.addProperty("created", token.created().toString());
        entry.addProperty("expires", token.expires().toString());
        entry.addProperty("lifetimeSeconds", token.lifetime().toSeconds());
        token.lastUsed().ifPresent(used -> entry.addProperty("lastUsed", used.toString()));
        entry.addProperty("counter", token.counter());
        token.client().ifPresent(client -> entry.addProperty("client", client));
        entry.addProperty("adminChecked", token.adminChecked().toString());
        return entry;
    }

    private static Optional<String> optional(JsonObject entry, String key) {
        JsonElement value = entry.get(key);
        return value == null || value.isJsonNull() ? Optional.empty() : Optional.of(value.getAsString());
    }
}
