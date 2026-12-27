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

package art.arcane.iris.probe.browser;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A file that Iris cannot use ends in a message for its author, and the module goes on. */
public final class BrokenPackTest {
    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    private final JsonObject files = new JsonObject();
    private final List<Expected> expected = new ArrayList<>();

    @Test
    public void namesTheFileAndThePlace() throws IOException, InterruptedException {
        broken("generators/cut.json", "{'composite': [{'zoom': 2", "$.composite[0]", "End of input");
        broken("generators/word.json", "generators", "$", "");
        broken("generators/style.json", "{'composite': [{}, {'style': {'style': 'NOPE'}}]}", "$.composite[1].style.style", "NOPE");
        broken("generators/number.json", "{'composite': [{'style': {'zoom': 'wide'}}]}", "$.composite[0].style.zoom", "wide");
        broken("generators/list.json", "{'composite': {'zoom': 2}}", "$.composite", "");
        broken("generators/hole.json", "{'composite': [{}, null, {}]}", "$.composite[1]", "Expected an object");
        limited("generators/image.json", "{'composite': [{'style': {'imageMap': 'map'}}]}", "", "map");
        broken("expressions/open.json", "{'expression': 'sin(x'}", "$.expression", "");
        broken("expressions/empty.json", "{}", "", "missing");
        broken("expressions/self.json", "{'variables': [{'name': 'me', 'styleValue': {'expression': 'self'}}], 'expression': 'me'}", "", "itself");
        limited("expressions/height.json", "{'variables': [{'name': 'h', 'engineStreamValue': 'HEIGHT'}], 'expression': 'h'}", "", "h needs the engine");
        broken("snippet/generator/loop.json", "{'fracture': ['snippet/generator/loop']}", "$.fracture[0]", "itself");
        broken("generators/part.json", "{'composite': ['snippet/generator/gone']}", "$.composite[0]", "no file snippet/generator/gone.json");
        broken("generators/formula.json", "{'composite': [{'style': {'expression': 'gone'}}]}", "$.composite[0].style.expression", "no file expressions/gone.json");
        broken("generators/zoom.json", "{'composite': [{}, {'style': {'fracture': {'zoom': 0}}}]}", "$.composite[1].style.fracture", "zoom");
        broken("biomes/link.json", "{'generators': {}}", "$.generators", "Expected a list");
        broken("biomes/entry.json", "{'children': ['a', {'biome': 'b', 'weight': 0}]}", "$.children[1]", "Weight");
        broken("regions/entry.json", "{'landBiomes': ['a', 3]}", "$.landBiomes[1]", "Expected a biome key");
        broken("dimensions/style.json", "{'regionStyle': {'style': 'NOPE'}}", "$.regionStyle.style", "NOPE");
        broken("loot/tries.json", "{'maxTries': 257}", "$.maxTries", "Expected at most 256");
        broken("loot/picks.json", "{'minPicked': -1}", "$.minPicked", "Expected at least 0");
        broken("loot/amount.json", "{'loot': [{'type': 'stick'}, {'type': 'stick', 'maxAmount': 65}]}", "$.loot[1].maxAmount", "Expected at most 64");
        broken("loot/entry.json", "{'loot': ['minecraft:stick']}", "$.loot[0]", "Expected an object");
        user("generators/loop.json", "{'composite': ['snippet/generator/loop']}", "snippet/generator/loop.json", "itself");
        put("expressions/fine.json", "{'expression': 'x + z'}");

        for (String build : BuiltModule.BUILDS) {
            JsonArray answers = BuiltModule.ask(build, files, requests(), work.newFolder().toPath()).getAsJsonArray("answers");
            for (int index = 0; index < expected.size(); index++) {
                expected.get(index).check(answers.get(index).toString(), answers.get(index).isJsonNull() ? null : answers.get(index).getAsJsonObject());
            }
            assertTrue("A file without a problem was reported", answers.get(expected.size()).isJsonNull());
        }
    }

    private JsonArray requests() {
        JsonArray requests = new JsonArray();
        expected.forEach(problem -> requests.add(check(problem.checked())));
        requests.add(check("expressions/fine.json"));
        return requests;
    }

    private static JsonObject check(String path) {
        JsonObject request = new JsonObject();
        request.addProperty("check", path);
        return request;
    }

    private void broken(String path, String text, String at, String message) {
        put(path, text);
        expected.add(new Expected(path, path, at, message, false));
    }

    private void limited(String path, String text, String at, String message) {
        put(path, text);
        expected.add(new Expected(path, path, at, message, true));
    }

    private void user(String path, String text, String brokenFile, String message) {
        put(path, text);
        expected.add(new Expected(path, brokenFile, "", message, false));
    }

    private void put(String path, String text) {
        files.addProperty(path, text.replace('\'', '"'));
    }

    private record Expected(String checked, String file, String at, String message, boolean limit) {
        private void check(String answer, JsonObject problem) {
            assertTrue(checked + " has no problem", problem != null);
            assertEquals(answer, file, problem.get("file").getAsString());
            assertTrue(answer, problem.get("at").getAsString().startsWith(at));
            assertTrue(answer, problem.get("message").getAsString().contains(message));
            assertEquals(answer, limit, problem.get("limit").getAsBoolean());
        }
    }
}
