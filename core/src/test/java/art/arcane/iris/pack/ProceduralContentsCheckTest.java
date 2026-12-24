package art.arcane.iris.pack;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProceduralContentsCheckTest {
    @Rule
    public final TemporaryFolder pack = new TemporaryFolder();

    @Before
    public void references() throws IOException {
        write("loot/crypt/rare.json", "{}");
        write("markers/town/farmer.json", "{}");
    }

    @Test
    public void acceptsEveryKindOfContents() throws IOException {
        write("procedural/crypt.json", """
                {"rooms":[{"furnish":[
                  {"loot":["crypt/rare","minecraft:chests/simple_dungeon"]},
                  {"block":"barrel[facing=up]","loot":["crypt/rare"]},
                  {"block":"minecraft:decorated_pot","loot":["minecraft:pots/trial_chambers/corridor"]},
                  {"block":"minecraft:spawner","spawner":"minecraft:zombie"},
                  {"block":"minecraft:spawner","spawner":"zombie"},
                  {"block":"minecraft:oak_wall_sign[facing=north]","sign":["one","two","three","four"]},
                  {"block":"minecraft:white_bed","marker":"town/farmer"},
                  {"block":"other_mod:crate","loot":["crypt/rare"]}]}],
                 "decorations":[{"block":"minecraft:chest","loot":["crypt/rare"],"max":1},{"at":"SIDE"},
                  {"palette":{"palette":[{"block":"minecraft:barrel"}]},"loot":["crypt/rare"]}]}""");
        assertEquals(List.of(), check());
    }

    @Test
    public void namesWhatCannotWork() throws IOException {
        Map<String, String> problems = Map.of(
                "{\"loot\":[\"crypt/missing\"]}", "unknown loot table crypt/missing",
                "{\"loot\":[\"Minecraft:Chests\"]}", "loot table Minecraft:Chests is not a key",
                "{\"block\":\"minecraft:stone\",\"loot\":[\"crypt/rare\"]}", "which stone cannot hold",
                "{\"block\":\"minecraft:ender_chest\",\"loot\":[\"minecraft:chests/igloo_chest\"]}", "which holds none",
                "{\"block\":\"minecraft:decorated_pot\",\"loot\":[\"crypt/rare\"]}", "which decorated_pot cannot hold",
                "{\"block\":\"minecraft:spawner\",\"spawner\":\"a zombie\"}", "is not a key such as minecraft:zombie",
                "{\"spawner\":\"minecraft:zombie\"}", "spawner is set on chest",
                "{\"marker\":\"town/baker\"}", "unknown marker town/baker",
                "{\"block\":\"minecraft:oak_planks\",\"sign\":[\"hello\"]}", "which is no sign",
                "{\"block\":\"minecraft:oak_sign\",\"sign\":[\"1\",\"2\",\"3\",\"4\",\"5\"]}", "a sign has 4 lines, not 5");
        for (Map.Entry<String, String> problem : problems.entrySet()) {
            write("snippet/procedural-fixture/one.json", problem.getKey());
            List<String> errors = check();
            assertEquals(errors.toString(), 1, errors.size());
            assertTrue(errors.toString(), errors.getFirst().startsWith("snippet/procedural-fixture/one.json — ")
                    && errors.getFirst().contains(problem.getValue()));
        }
    }

    @Test
    public void aDecorationIsAVineUntilItNamesItsBlock() throws IOException {
        write("procedural/oak.json", "{\"decorations\":[{\"loot\":[\"crypt/rare\"]}]}");
        assertTrue(check().toString(), check().getFirst().contains("which vine cannot hold"));
    }

    @Test
    public void looksIntoLayoutsToo() throws IOException {
        String dungeon = "{\"layout\":{\"dungeon\":{\"overgrowth\":[{\"at\":\"SIDE\"}],\"contents\":[{\"furniture\":[{\"at\":\"WALL\",\"blocks\":[{\"fixture\":{\"loot\":[\"crypt/%s\"]}}]}]}]}}}";
        write("structures/crypt.json", dungeon.formatted("rare"));
        assertEquals(List.of(), check());

        write("structures/crypt.json", dungeon.formatted("missing"));
        write("snippet/dungeon-room/cell.json", "{\"furniture\":[{\"blocks\":[{\"fixture\":{\"marker\":\"town/baker\"}}]}]}");
        assertEquals(List.of("structures/crypt.json — unknown loot table crypt/missing", "snippet/dungeon-room/cell.json — unknown marker town/baker"), check());
    }

    @Test
    public void looksIntoSnippetsThatHoldAList() throws IOException {
        write("snippet/procedural-part/rooms.json", "[{\"loot\":[\"crypt/rare\"]},{\"loot\":[\"crypt/missing\"]},{\"marker\":\"town/baker\"}]");
        assertEquals(List.of("snippet/procedural-part/rooms.json — unknown loot table crypt/missing",
                "snippet/procedural-part/rooms.json — unknown marker town/baker"), check());
    }

    private List<String> check() {
        List<String> errors = new ArrayList<>();
        ProceduralContentsCheck.validate(pack.getRoot(), errors);
        return errors;
    }

    private void write(String path, String content) throws IOException {
        Path file = pack.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
