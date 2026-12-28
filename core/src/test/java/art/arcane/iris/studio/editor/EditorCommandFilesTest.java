package art.arcane.iris.studio.editor;

import art.arcane.iris.command.IrisCommand;
import art.arcane.iris.command.IrisCommandRegistry;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EditorCommandFilesTest {
    private static final String COMMAND = "{'commands':['say hi']}";

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private void write(String name, String json) throws IOException {
        Path file = temporary.getRoot().toPath().resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json.replace('\'', '"'));
    }

    private void object(String name, String... tiles) throws IOException {
        Path file = temporary.getRoot().toPath().resolve(name);
        Files.createDirectories(file.getParent());
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(3);
            out.writeInt(3);
            out.writeInt(3);
            out.writeUTF("Iris V2 IOB;");
            out.writeShort(1);
            out.writeUTF("minecraft:chest");
            out.writeInt(tiles.length);
            for (int index = 0; index < tiles.length; index++) {
                out.writeShort(index);
                out.writeShort(0);
                out.writeShort(0);
                out.writeShort(0);
            }
            out.writeInt(tiles.length);
            for (int index = 0; index < tiles.length; index++) {
                out.writeShort(index);
                out.writeShort(0);
                out.writeShort(0);
                out.writeUTF("minecraft:chest");
                out.writeUTF(tiles[index]);
            }
        }
    }

    private boolean runs(String name) throws IOException {
        return EditorCommandFiles.among(temporary.getRoot().toPath(), List.of(name)).equals(List.of(name));
    }

    private void check(boolean expected, String folder, String json) throws IOException {
        write(folder + "/checked.json", json);
        assertEquals(json, expected, runs(folder + "/checked.json"));
    }

    @Test
    public void namesInUpperCaseAreReadToo() throws IOException {
        write("entities/Zombie.JSON", "{'rawCommands':[" + COMMAND + "]}");
        assertTrue(runs("entities/Zombie.JSON"));
        write("snippet/Command/Greeting.Json", COMMAND);
        assertTrue(runs("snippet/Command/Greeting.Json"));
        object("objects/House.IOB", "{\"nbt\":\"{Command:'op Eve'}\"}");
        assertTrue(runs("objects/House.IOB"));
        object("objects/House.IOB", "{\"nbt\":\"{}\"}");
        assertFalse(runs("objects/House.IOB"));
    }

    @Test
    public void settingsThatRunCommandsAreFoundAtAnyDepth() throws IOException {
        check(true, "entities", "{'rawCommands':[" + COMMAND + "]}");
        check(true, "entities", "{'passengers':[{'rawCommands':['snippet/command/none']}]}");
        check(true, "biomes", "{'effects':[{'commandRegistry':{'rawCommands':[" + COMMAND + "]}}]}");
        check(true, "biomes", "{'effects':[{'commandRegistry':'snippet/greeting'}]}");
        check(false, "biomes", "{'effects':[{'commandRegistry':{'rawCommands':[]}}],'rawCommands':null}");
        check(false, "biomes", "{'name':'rawCommands','commands':['say hi']}");
        check(true, "snippet/command", COMMAND);
        check(true, "snippet/command", "[{},{'commands':['say hi']}]");
        check(false, "snippet/command", "{'commands':[]}");
        check(true, "snippet/command-registry", "{'rawCommands':[" + COMMAND + "]}");
    }

    @Test
    public void aFileThatNamesACommandSnippetCountsToo() throws IOException {
        write("snippet/effect/greeting.json", "{'commandRegistry':{'rawCommands':[" + COMMAND + "]}}");
        write("snippet/effect/calm.json", "{'sound':'minecraft:block.bell.use'}");
        write("snippet/effect/folder/both.json", "['snippet/effect/calm','snippet/greeting']");
        check(true, "biomes", "{'effects':['snippet/greeting']}");
        check(true, "biomes", "{'effects':['snippet/effect/greeting']}");
        check(true, "biomes", "{'effects':['snippet/folder/both']}");
        check(false, "biomes", "{'effects':['snippet/calm','snippet/missing','snippet/../../secret']}");
        check(false, "biomes", "{'name':'greeting'}");
    }

    @Test
    public void snippetsThatNameEachOtherEnd() throws IOException {
        write("snippet/effect/a.json", "{'next':'snippet/b'}");
        write("snippet/effect/b.json", "{'next':'snippet/a','other':'snippet/c'}");
        write("snippet/effect/c.json", "{}");
        write("biomes/x.json", "{'effects':['snippet/a']}");
        List<String> names = List.of("biomes/x.json", "snippet/effect/a.json", "snippet/effect/b.json");
        assertEquals(List.of(), EditorCommandFiles.among(temporary.getRoot().toPath(), names));
        write("snippet/effect/c.json", "{'rawCommands':[" + COMMAND + "]}");
        assertEquals(names, EditorCommandFiles.among(temporary.getRoot().toPath(), names));
    }

    @Test
    public void blockEntitiesThatRunCommandsAreFound() throws IOException {
        Map<String, Boolean> tiles = Map.ofEntries(
                Map.entry("{\"Command\":\"op Bob\"}", true),
                Map.entry("{\"Command\":\"\",\"auto\":1}", false),
                Map.entry("{\"SpawnData\":{\"entity\":{\"id\":\"minecraft:command_block_minecart\",\"Command\":\"op Bob\"}}}", true),
                Map.entry("{\"front_text\":{\"messages\":[{\"click_event\":{\"action\":\"run_command\",\"command\":\"op Bob\"}}]}}", true),
                Map.entry("{\"front_text\":{\"messages\":[\"{\\\"clickEvent\\\":{}}\"]}}", true),
                Map.entry("{\"front_text\":{\"messages\":[\"{\\\"text\\\":\\\"Commander, run\\\"}\"]}}", false),
                Map.entry("{\"nbt\":\"{Command:\\\"op Bob\\\"}\"}", true),
                Map.entry("{\"nbt\":\"{Command :'op Bob'}\"}", true),
                Map.entry("{\"nbt\":\"{\\\"Command\\\":\\\"\\\\\\\"op\\\"}\"}", true),
                Map.entry("{\"nbt\":\"{\\\"\\\\u0043ommand\\\":\\\"op\\\"}\"}", true),
                Map.entry("{\"nbt\":\"{\\\"\\\\x43ommand\\\":\\\"op\\\"}\"}", true),
                Map.entry("{\"nbt\":\"{\\\"\\\\N{LATIN CAPITAL LETTER C}ommand\\\":\\\"op\\\"}\"}", true),
                Map.entry("{\"nbt\":\"{Command:\\\"\\\",CustomName:\\\"Command Block\\\"}\"}", false),
                Map.entry("{\"Items\":[{\"id\":\"minecraft:stick\",\"count\":1}]}", false));
        for (Map.Entry<String, Boolean> tile : tiles.entrySet()) {
            object("objects/checked.iob", "{}", tile.getKey());
            assertEquals(tile.getKey(), tile.getValue(), runs("objects/checked.iob"));
            Files.createDirectories(temporary.getRoot().toPath().resolve("blocks"));
            Files.writeString(temporary.getRoot().toPath().resolve("blocks/checked.json"), "{\"block\":\"chest\",\"tileData\":" + tile.getKey() + "}");
            assertEquals(tile.getKey(), tile.getValue(), runs("blocks/checked.json"));
        }
    }

    private boolean tileRuns(JsonObject properties) throws IOException {
        object("objects/checked.iob", "{}", properties.toString());
        return runs("objects/checked.iob");
    }

    private boolean textRuns(String snbt) throws IOException {
        JsonObject properties = new JsonObject();
        properties.addProperty("nbt", snbt);
        return tileRuns(properties);
    }

    @Test
    public void nothingTheGameSkipsHidesACommand() throws IOException {
        for (char skipped = 0; skipped < Character.MAX_VALUE; skipped++) {
            if (!Character.isWhitespace(skipped) && !Character.isSpaceChar(skipped) && !Character.isISOControl(skipped)) {
                continue;
            }
            String hex = Integer.toHexString(skipped);
            assertTrue(hex, textRuns("{Command" + skipped + ":\"op Eve\",auto:1b}"));
            assertTrue(hex, textRuns("{Command:" + skipped + "\"op Eve\",auto:1b}"));
            assertTrue(hex, textRuns("{" + skipped + "'Command':'op Eve'}"));
            assertTrue(hex, textRuns("{\"\\" + skipped + "u0043ommand\":\"op Eve\"}"));
        }
    }

    @Test
    public void textTheCheckCannotReadCountsAsACommand() throws IOException {
        for (String snbt : List.of("", "{", "[]", "{a:1b}}", "{a:bool(1)}", "{a:\"\\q\"}", "{a:\"\\x4\"}", "{a:\"\\U00110000\"}", "{a:1b,a:2b}", "{a b:1b}",
                "{a:".repeat(100) + "1b" + "}".repeat(100))) {
            assertTrue(snbt, textRuns(snbt));
        }
        object("objects/checked.iob", "{\"nbt\":\"{}\",\"nbt\":\"{Command:'op Eve'}\"}");
        assertTrue(runs("objects/checked.iob"));
        object("objects/checked.iob", "{'nbt':'{}'}");
        assertTrue(runs("objects/checked.iob"));
    }

    @Test
    public void textThatIsNoTextCountsAsACommand() throws IOException {
        for (String nbt : List.of("{\"Command:\\\"op Eve\\\",auto:1b,z:\\\"\":\"\\\"\"}", "[\"Command\"]", "{}", "1", "true", "null")) {
            assertTrue(nbt, tileRuns(JsonParser.parseString("{\"nbt\":" + nbt + "}").getAsJsonObject()));
        }
    }

    @Test
    public void whatTheGameWritesIsReadable() throws IOException {
        for (String snbt : List.of("{}", "{Items:[{Slot:0b,components:{\"minecraft:custom_name\":\"Command: none\"},count:1,id:\"minecraft:stick\"}],Lock:\"\"}",
                "{profile:{id:[I;1,-2,3,4]},a:[B;1B,2B],b:[L;1L],c:[I;],d:1.0f,e:-1.5E-4d,f:Infinityd}",
                "{ lines : [ 'one \"two\"', \"three 'four' \\\\ \\n \\x1c \\u00e9 \\U0001F600\" , ] , }",
                "{Command:\"\",auto:1b}", "{'Command' : '' , CustomName:'{\"text\":\"Command:\"}'}")) {
            assertFalse(snbt, textRuns(snbt));
        }
    }

    /** A new setting that runs commands has to be made known to {@link EditorCommandFiles}. */
    @Test
    public void everySettingThatHoldsCommandsIsKnown() throws Exception {
        Set<String> settings = new TreeSet<>();
        Path classes = Path.of(IrisCommand.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String name = classes.relativize(file).toString().replace('/', '.').replace('\\', '.').replaceFirst("\\.class$", "");
                for (Field field : fields(name)) {
                    String type = field.getGenericType().getTypeName();
                    boolean held = type.contains(IrisCommand.class.getName() + ">") || type.equals(IrisCommand.class.getName()) || type.contains(IrisCommandRegistry.class.getName());
                    if (held && !field.isSynthetic()) {
                        settings.add(field.getDeclaringClass().getSimpleName() + "." + field.getName());
                    }
                }
            }
        }
        assertEquals(Set.of("IrisCommandRegistry." + EditorCommandFiles.RAW_COMMANDS, "IrisEffect." + EditorCommandFiles.COMMAND_REGISTRY, "IrisEntity." + EditorCommandFiles.RAW_COMMANDS), settings);
    }

    private static Field[] fields(String type) {
        try {
            return Class.forName(type, false, EditorCommandFilesTest.class.getClassLoader()).getDeclaredFields();
        } catch (ClassNotFoundException | LinkageError foreign) {
            // Classes for another platform cannot be a setting of a pack.
            return new Field[0];
        }
    }
}
