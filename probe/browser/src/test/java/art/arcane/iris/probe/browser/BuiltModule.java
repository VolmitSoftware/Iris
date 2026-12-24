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

import art.arcane.iris.probe.DesktopMaps;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** The files of the browserModule task, run in Node. */
final class BuiltModule {
    static final List<String> BUILDS = List.of("wasm", "script", "desktop");
    private static final double TOLERANCE = 1.0E-9D;
    private static final Path FOLDER = Path.of(System.getProperty("iris.browser.module"));
    private static final Path SCRIPTS = Path.of("src/test/javascript").toAbsolutePath();
    private static final Gson GSON = new Gson();

    private BuiltModule() {
    }

    /** The answers of one build to the requests, as serve.cjs describes them. */
    static JsonObject ask(String build, JsonObject files, JsonArray requests, Path work) throws IOException, InterruptedException {
        if (isDesktop(build)) {
            return DesktopMaps.ask(files, requests);
        }
        JsonObject question = new JsonObject();
        question.add("files", files);
        question.add("asked", requests);
        Path asked = Files.writeString(work.resolve("requests.json"), GSON.toJson(question));
        Path answers = work.resolve("answers.json");
        node(SCRIPTS.resolve("serve.cjs").toString(), FOLDER.toString(), build, asked.toString(), answers.toString());
        return JsonParser.parseString(Files.readString(answers)).getAsJsonObject();
    }

    static void test(String script) throws IOException, InterruptedException {
        for (String build : BUILDS.stream().filter(name -> !isDesktop(name)).toList()) {
            node(SCRIPTS.resolve(script).toString(), FOLDER.toString(), build);
        }
    }

    static double[] values(JsonElement answer) {
        if (!answer.getAsJsonObject().has("values")) {
            throw new AssertionError("Not sampled: " + answer);
        }
        ByteBuffer bytes = ByteBuffer.wrap(Base64.getDecoder().decode(answer.getAsJsonObject().get("values").getAsString()))
                .order(ByteOrder.LITTLE_ENDIAN);
        double[] values = new double[bytes.remaining() / Double.BYTES];
        bytes.asDoubleBuffer().get(values);
        return values;
    }

    /** The desktop runs the classes of Iris and must not differ at all, but sends floats. */
    static boolean matches(String build, double iris, double answer) {
        return isDesktop(build) ? Float.compare((float) iris, (float) answer) == 0
                : Double.compare(iris, answer) == 0 || Math.abs(iris - answer) <= TOLERANCE;
    }

    private static boolean isDesktop(String build) {
        return build.equals("desktop");
    }

    private static void node(String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("node"));
        command.addAll(List.of(arguments));
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException missing) {
            throw new IOException("The browser module is tested in Node 24 or newer, which must be on the PATH", missing);
        }
        String output = new String(process.getInputStream().readAllBytes());
        if (process.waitFor() != 0) {
            throw new AssertionError(output);
        }
    }
}
