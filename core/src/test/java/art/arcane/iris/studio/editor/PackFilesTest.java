package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.service.EditorError;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackFilesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private EditorSnapshot pack;

    @Before
    public void prepare() throws IOException {
        pack = EditorBench.pineCoast(temporary.getRoot().toPath());
    }

    private void noise(String name, int bytes) throws IOException {
        byte[] noise = new byte[bytes];
        new Random(name.hashCode()).nextBytes(noise);
        Files.createDirectories(pack.root().resolve(name).getParent());
        Files.write(pack.root().resolve(name), noise);
    }

    private static byte[] archive(JsonObject answer) {
        return Base64.getDecoder().decode(answer.get("archive").getAsString());
    }

    @Test
    public void theRequestOfTheContractGetsItsAnswer() throws Exception {
        noise("objects/huge.iob", EditorParts.PIECE);
        JsonObject answer = PackFiles.answer(pack, PackFiles.names(EditorBench.fixture("files-request")));
        JsonObject expected = EditorBench.fixture("files-answer");
        assertEquals(expected.get("large"), answer.get("large"));
        assertEquals(expected.get("gone"), answer.get("gone"));
        Map<String, byte[]> files = ZipFiles.read(archive(answer));
        assertEquals(ZipFiles.read(archive(expected)).keySet(), files.keySet());
        assertArrayEquals(Files.readAllBytes(pack.root().resolve("images/coast.png")), files.get("images/coast.png"));
    }

    @Test
    public void anAnswerStopsAtItsSizeAndTheRestIsAskedForAgain() throws Exception {
        Set<String> asked = new LinkedHashSet<>();
        for (int index = 0; index < 7; index++) {
            noise("objects/rock" + index + ".iob", 150 << 10);
            asked.add("objects/rock" + index + ".iob");
        }
        List<String> received = new ArrayList<>();
        int requests = 0;
        while (!asked.isEmpty()) {
            JsonObject answer = PackFiles.answer(pack, asked);
            byte[] archive = archive(answer);
            assertTrue(archive.length <= EditorParts.PIECE);
            Set<String> names = ZipFiles.read(archive).keySet();
            assertEquals("in the order asked", asked.stream().limit(names.size()).toList(), names.stream().sorted().toList());
            received.addAll(names);
            asked.removeAll(names);
            requests++;
        }
        assertEquals(7, received.size());
        assertEquals(2, requests);
    }

    @Test
    public void whatStudioMayNotSeeIsGone() throws Exception {
        EditorBench.write(pack, "biomes/service-account.json", "private");
        EditorBench.write(pack, ".iris/schema/biome.json", "private");
        JsonObject answer = PackFiles.answer(pack, new LinkedHashSet<>(List.of("biomes/service-account.json", ".iris/schema/biome.json", "plugins/other.json")));
        assertEquals(3, answer.getAsJsonArray("gone").size());
        assertEquals(Set.of(), ZipFiles.read(archive(answer)).keySet());
    }

    @Test
    public void malformedRequestsAreRefused() {
        for (String body : List.of("{}", "{'files':[]}", "{'files':'a'}", "{'files':[1]}", "{'files':['../a.json']}", "{'files':['/a']}", "{'files':['a'],'more':1}",
                "{'files':[" + "'a',".repeat(PackFiles.MAX_NAMES) + "'a']}")) {
            EditorError refused = assertThrows(body.substring(0, Math.min(40, body.length())), EditorError.class, () -> PackFiles.names(EditorBench.json(body)));
            assertEquals(EditorError.Code.INVALID_REQUEST, refused.code());
        }
    }
}
