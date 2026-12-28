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

package art.arcane.iris.probe;

import art.arcane.iris.probe.browser.PreviewPack;
import art.arcane.iris.probe.browser.Target;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** Asks the maps of the desktop what serve.cjs asks the browser module, and answers in the same form. */
public final class DesktopMaps {
    private static final int HANDLE = 7;

    private final BlockingQueue<byte[]> answers = new LinkedBlockingQueue<>();
    private final StudioMaps maps = new StudioMaps(answers::add);
    private int fresh = 1;

    private DesktopMaps() {
    }

    public static JsonObject ask(JsonObject files, JsonArray requests) throws InterruptedException {
        return new DesktopMaps().answers(files.deepCopy(), requests);
    }

    private JsonObject answers(JsonObject files, JsonArray requests) throws InterruptedException {
        JsonObject answers = new JsonObject();
        answers.add("styles", names(ask(0, new Frame(1))));
        ask(0, files(files));
        JsonArray given = new JsonArray();
        for (JsonElement element : requests) {
            JsonObject request = element.getAsJsonObject();
            if (request.has("change")) {
                JsonObject change = request.getAsJsonObject("change");
                change.entrySet().forEach(file -> files.add(file.getKey(), file.getValue()));
                ask(0, files(change));
            }
            int pack = request.has("fresh") ? fresh++ : 0;
            if (pack != 0) {
                ask(pack, files(files));
            }
            try {
                given.add(answer(pack, request));
            } catch (Refused refused) {
                given.add(refused.problem);
            }
            if (pack != 0) {
                ask(pack, new Frame(9));
            }
        }
        ask(0, new Frame(9));
        answers.add("answers", given);
        return answers;
    }

    private JsonElement answer(int pack, JsonObject request) throws InterruptedException {
        if (request.has("check")) {
            ask(pack, new Frame(8).string(request.get("check").getAsString()));
            return JsonNull.INSTANCE;
        }
        return request.has("ores") ? ores(pack, request) : request.has("solids") ? solids(pack, request) : request.has("chests") ? chests(pack, request.getAsJsonObject("chests")) : request.has("world") ? map(pack, request)
                : request.has("cave") ? cave(pack, request) : field(pack, request);
    }

    private JsonArray chests(int pack, JsonObject chests) throws InterruptedException {
        JsonArray sizes = chests.getAsJsonArray("sizes");
        Frame frame = new Frame(11).string(chests.get("table").getAsString()).number(chests.get("from").getAsInt())
                .number(chests.get("to").getAsInt()).number(sizes.size());
        sizes.forEach(size -> frame.number(size.getAsInt()));
        return numbers(ask(pack, frame));
    }

    private JsonArray ores(int pack, JsonObject request) throws InterruptedException {
        JsonObject ores = request.getAsJsonObject("ores");
        ask(pack, new Frame(16).number(HANDLE).string(ores.get("ores").toString()).whole(seed(ores)));
        JsonArray blocks = request.getAsJsonArray("blocks");
        Frame read = new Frame(17).number(HANDLE).number(blocks.size() / 3);
        blocks.forEach(number -> read.number(number.getAsInt()));
        return numbers(ask(pack, read));
    }

    private JsonArray solids(int pack, JsonObject request) throws InterruptedException {
        JsonObject world = request.getAsJsonObject("world");
        ask(pack, new Frame(5).number(HANDLE).string(world.get("dimension").getAsString()).whole(seed(world)));
        Frame solids = new Frame(15).number(HANDLE);
        request.getAsJsonArray("solids").forEach(number -> solids.number(number.getAsInt()));
        return numbers(ask(pack, solids));
    }

    private static JsonArray numbers(ByteBuffer in) {
        JsonArray numbers = new JsonArray();
        while (in.hasRemaining()) {
            numbers.add(in.getInt());
        }
        return numbers;
    }

    private JsonObject field(int pack, JsonObject request) throws InterruptedException {
        JsonObject open = request.getAsJsonObject("open");
        PreviewPack.Kind kind = open.has("generator") ? PreviewPack.Kind.GENERATOR
                : open.has("expression") ? PreviewPack.Kind.EXPRESSION : PreviewPack.Kind.STYLE;
        JsonElement value = open.get(kind.name().toLowerCase());
        boolean key = value.isJsonPrimitive() && kind != PreviewPack.Kind.STYLE;
        if (value.isJsonPrimitive() && !key) {
            JsonObject style = new JsonObject();
            style.add("style", value);
            value = style;
        }
        ask(pack, new Frame(3).number(HANDLE).one(kind.ordinal()).one(key ? 0 : 1).string(key ? value.getAsString() : value.toString())
                .whole(seed(open)));
        JsonObject answer = new JsonObject();
        if (request.has("places")) {
            JsonArray places = request.getAsJsonArray("places");
            Frame read = new Frame(10).number(HANDLE).number(places.size() / 3);
            places.forEach(number -> read.decimal(number.getAsDouble()));
            answer.addProperty("values", doubles(List.of(ask(pack, read)), places.size() / 3));
            return answer;
        }
        JsonObject grid = request.getAsJsonObject("grid");
        boolean cut = grid.has("y") && !grid.get("y").isJsonNull();
        List<ByteBuffer> pieces = new ArrayList<>();
        for (int[] rows : pieces(grid)) {
            pieces.add(ask(pack, grid(new Frame(4).number(HANDLE), grid, rows).one(cut ? 1 : 0).decimal(cut ? grid.get("y").getAsDouble() : 0D)));
        }
        ask(pack, new Frame(7).number(HANDLE));
        answer.addProperty("values", doubles(pieces, cells(grid)));
        return answer;
    }

    private JsonObject cave(int pack, JsonObject request) throws InterruptedException {
        JsonObject cave = request.getAsJsonObject("cave");
        ByteBuffer opened = ask(pack, new Frame(12).number(HANDLE).string(cave.get("cave").toString()).string(cave.get("key").getAsString())
                .string(cave.get("dimension").getAsString()).whole(seed(cave)).whole(cave.has("offset") ? cave.get("offset").getAsLong() : 0L)
                .number(cave.get("ground").getAsInt()));
        JsonObject answer = new JsonObject();
        answer.addProperty("seed", Long.toString(opened.getLong()));
        boolean density = opened.get() != 0;
        answer.add("biomes", names(opened));
        JsonObject box = request.getAsJsonObject("box");
        Frame fill = new Frame(13).number(HANDLE);
        int blocks = 1;
        for (String name : new String[]{"x", "y", "z", "width", "height", "depth", "step"}) {
            fill.number(box.get(name).getAsInt());
            blocks *= name.matches("width|height|depth") ? box.get(name).getAsInt() : 1;
        }
        ByteBuffer filled = ask(pack, fill.one(density ? 1 : 0));
        byte[] cells = new byte[blocks];
        filled.get(cells);
        answer.addProperty("cells", Base64.getEncoder().encodeToString(cells));
        if (density) {
            answer.addProperty("values", doubles(List.of(filled), blocks));
        }
        return answer;
    }

    private JsonObject map(int pack, JsonObject request) throws InterruptedException {
        JsonObject grid = request.getAsJsonObject("grid");
        JsonObject world = request.getAsJsonObject("world");
        ByteBuffer opened = ask(pack, new Frame(5).number(HANDLE).string(world.get("dimension").getAsString()).whole(seed(world)));
        opened.getInt();
        JsonObject answer = new JsonObject();
        for (String level : new String[]{"bottom", "top", "fluid", "bendStep"}) {
            answer.addProperty(level, opened.getInt());
        }
        JsonArray regions = names(opened);
        JsonArray biomes = names(opened);
        JsonArray colors = names(opened);
        JsonObject colored = new JsonObject();
        for (int biome = 0; biome < biomes.size(); biome++) {
            if (!colors.get(biome).getAsString().isEmpty()) {
                colored.add(biomes.get(biome).getAsString(), colors.get(biome));
            }
        }
        answer.add("colors", colored);
        answer.add("missing", names(opened));
        JsonArray grounds = new JsonArray();
        for (JsonElement place : request.has("grounds") ? request.getAsJsonArray("grounds") : new JsonArray()) {
            JsonArray column = place.getAsJsonArray();
            grounds.add(names(ask(pack, new Frame(14).number(HANDLE).number(column.get(0).getAsInt()).number(column.get(1).getAsInt()))));
        }
        answer.add("ground", grounds);
        int bits = 0;
        for (Target target : Target.values()) {
            String name = target.name().toLowerCase();
            if (!request.has("targets") || request.getAsJsonArray("targets").toString().contains("\"" + name + "\"")) {
                bits |= 1 << target.ordinal();
                answer.add(name, new JsonArray());
            }
        }
        List<ByteBuffer> heights = new ArrayList<>();
        for (int[] rows : pieces(grid)) {
            ByteBuffer piece = ask(pack, grid(new Frame(6).number(HANDLE).number(bits), grid, rows));
            int cells = (rows[1] - rows[0]) * grid.get("width").getAsInt();
            for (Target target : Target.of(bits)) {
                if (target == Target.HEIGHT) {
                    heights.add(piece.slice(piece.position(), cells * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN));
                    piece.position(piece.position() + cells * Float.BYTES);
                    continue;
                }
                JsonArray cellsOfTarget = answer.getAsJsonArray(target.name().toLowerCase());
                for (int cell = 0; cell < cells; cell++) {
                    int number = Short.toUnsignedInt(piece.getShort());
                    cellsOfTarget.add(number == Target.NONE ? "" : (target == Target.REGION ? regions : biomes).get(number).getAsString());
                }
            }
        }
        answer.remove("height");
        if (!heights.isEmpty()) {
            answer.addProperty("values", doubles(heights, cells(grid)));
        }
        return answer;
    }

    /** Two pieces, so that a mistake about the first row shows. */
    private static int[][] pieces(JsonObject grid) {
        int height = grid.get("height").getAsInt();
        return new int[][]{{0, height / 3 + 1}, {height / 3 + 1, height}};
    }

    private static int cells(JsonObject grid) {
        return grid.get("width").getAsInt() * grid.get("height").getAsInt();
    }

    private static long seed(JsonObject open) {
        return open.has("seed") ? Long.parseLong(open.get("seed").getAsString()) : 0L;
    }

    private static Frame grid(Frame frame, JsonObject grid, int[] rows) {
        for (String name : new String[]{"x", "z", "step"}) {
            frame.decimal(grid.get(name).getAsDouble());
        }
        for (String name : new String[]{"column", "row", "width"}) {
            frame.number(grid.has(name) ? grid.get(name).getAsInt() : 0);
        }
        return frame.number(rows[0]).number(rows[1]);
    }

    private static Frame files(JsonObject files) {
        Frame frame = new Frame(2).number(files.size());
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            frame.string(file.getKey()).string(file.getValue().getAsString());
        }
        return frame.number(0);
    }

    private static JsonArray names(ByteBuffer in) {
        JsonArray names = new JsonArray();
        for (int count = in.getInt(); count > 0; count--) {
            names.add(string(in));
        }
        return names;
    }

    private static String string(ByteBuffer in) {
        byte[] text = new byte[in.getInt()];
        in.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }

    private static String doubles(List<ByteBuffer> pieces, int cells) {
        ByteBuffer values = ByteBuffer.allocate(cells * Double.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (ByteBuffer piece : pieces) {
            while (piece.hasRemaining()) {
                values.putDouble(piece.getFloat());
            }
        }
        if (values.hasRemaining()) {
            throw new AssertionError("Cells are missing: " + values);
        }
        return Base64.getEncoder().encodeToString(values.array());
    }

    /** The body of the answer. */
    private ByteBuffer ask(int pack, Frame frame) throws InterruptedException {
        maps.accept(frame.of(pack));
        ByteBuffer answer = ByteBuffer.wrap(answers.take()).order(ByteOrder.LITTLE_ENDIAN);
        if (answer.getInt() != pack) {
            throw new AssertionError("Another pack has answered");
        }
        if (answer.get() == 0) {
            return answer;
        }
        JsonObject problem = new JsonObject();
        for (String part : new String[]{"file", "at", "message"}) {
            problem.addProperty(part, string(answer));
        }
        problem.addProperty("limit", string(answer).equals("limit"));
        throw new Refused(problem);
    }

    private static final class Refused extends RuntimeException {
        private final JsonObject problem;

        private Refused(JsonObject problem) {
            super(problem.toString());
            this.problem = problem;
        }
    }

    private static final class Frame {
        private final int operation;
        private final ByteArrayOutputStream body = new ByteArrayOutputStream();

        private Frame(int operation) {
            this.operation = operation;
        }

        private Frame one(int value) {
            body.write(value);
            return this;
        }

        private Frame number(int value) {
            return bytes(ByteBuffer.allocate(Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).putInt(value));
        }

        private Frame whole(long value) {
            return bytes(ByteBuffer.allocate(Long.BYTES).order(ByteOrder.LITTLE_ENDIAN).putLong(value));
        }

        private Frame decimal(double value) {
            return bytes(ByteBuffer.allocate(Double.BYTES).order(ByteOrder.LITTLE_ENDIAN).putDouble(value));
        }

        private Frame string(String text) {
            byte[] encoded = text.getBytes(StandardCharsets.UTF_8);
            return number(encoded.length).bytes(ByteBuffer.wrap(encoded));
        }

        private Frame bytes(ByteBuffer bytes) {
            body.writeBytes(bytes.array());
            return this;
        }

        private byte[] of(int pack) {
            return ByteBuffer.allocate(Integer.BYTES + 1 + body.size()).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(pack).put((byte) operation).put(body.toByteArray()).array();
        }
    }
}
