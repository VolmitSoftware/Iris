package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.service.EditorError;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class EditorUploadsTest {
    private static final String TOKEN = "tok_Ab3dEf6hIj9kLm2n";

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final EditorBench.Time clock = new EditorBench.Time();
    private Path folder;
    private EditorUploads uploads;

    @Before
    public void prepare() throws IOException {
        folder = temporary.getRoot().toPath().resolve("uploads");
        uploads = new EditorUploads(folder, clock);
    }

    private static JsonObject archive(Map<String, byte[]> files) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("archive", Base64.getEncoder().encodeToString(ZipFiles.zip(files)));
        return body;
    }

    private static JsonObject piece(byte[] file, int from, int to) {
        JsonObject body = new JsonObject();
        body.addProperty("sha256", EditorSnapshot.digest(file));
        body.addProperty("bytes", file.length);
        body.addProperty("at", from);
        body.addProperty("data", Base64.getEncoder().encodeToString(Arrays.copyOfRange(file, from, to)));
        return body;
    }

    private static byte[] noise(int bytes, long seed) {
        byte[] noise = new byte[bytes];
        new Random(seed).nextBytes(noise);
        return noise;
    }

    private EditorError refused(JsonObject body) {
        return assertThrows(EditorError.class, () -> uploads.take(TOKEN, body));
    }

    @Test
    public void anArchiveIsHeldAndItsRepeatIsAnsweredAlike() throws Exception {
        String hash = EditorBench.fixture("upload-answer").getAsJsonArray("held").get(0).getAsString();
        assertTrue(uploads.find(TOKEN, hash).isEmpty());
        for (int time = 0; time < 2; time++) {
            assertEquals(EditorBench.fixture("upload-answer"), uploads.take(TOKEN, EditorBench.fixture("upload-archive")));
        }
        assertEquals("{\"name\":\"Wide Plains\"}", Files.readString(uploads.find(TOKEN, hash).orElseThrow()));
        assertTrue("another pairing has its own", uploads.find("tok_other", hash).isEmpty());
    }

    @Test
    public void piecesMakeAFileAndTheirRepeatsChangeNothing() throws Exception {
        for (int time = 0; time < 2; time++) {
            assertEquals(EditorBench.fixture("upload-answer-unfinished"), uploads.take(TOKEN, EditorBench.fixture("upload-part-1")));
        }
        for (int time = 0; time < 2; time++) {
            assertEquals(EditorBench.fixture("upload-answer"), uploads.take(TOKEN, EditorBench.fixture("upload-part-2")));
        }
        assertEquals(EditorBench.fixture("upload-answer"), uploads.take(TOKEN, EditorBench.fixture("upload-part-1")));
    }

    @Test
    public void aPieceMayOverlapWhatIsHeld() throws Exception {
        byte[] file = noise(1000, 1);
        uploads.take(TOKEN, piece(file, 0, 600));
        uploads.take(TOKEN, piece(file, 300, 800));
        uploads.take(TOKEN, piece(file, 100, 200));
        uploads.take(TOKEN, piece(file, 700, 1000));
        assertArrayEquals(file, Files.readAllBytes(uploads.find(TOKEN, EditorSnapshot.digest(file)).orElseThrow()));
    }

    @Test
    public void aPieceBehindWhatIsHeldLearnsWhereToGoOn() throws Exception {
        byte[] file = noise(1000, 2);
        EditorError nothing = refused(piece(file, 500, 1000));
        assertEquals(EditorError.Code.INVALID_REQUEST, nothing.code());
        assertEquals(0, nothing.extra().get("at").getAsInt());
        uploads.take(TOKEN, piece(file, 0, 400));
        assertEquals(400, refused(piece(file, 500, 1000)).extra().get("at").getAsInt());
    }

    @Test
    public void aContentWithAnotherHashIsNotKept() throws Exception {
        byte[] file = noise(1000, 3);
        JsonObject wrong = piece(file, 0, 1000);
        wrong.addProperty("sha256", "a".repeat(64));
        assertEquals(0, refused(wrong).extra().get("at").getAsInt());
        assertEquals(EditorError.Code.INVALID_REQUEST, refused(archive(Map.of("a".repeat(64), file))).code());
        assertTrue(uploads.find(TOKEN, "a".repeat(64)).isEmpty());
        assertEquals("nothing is left behind", 0, Files.list(folder.resolve(TOKEN)).count());
    }

    @Test
    public void malformedUploadsAreRefused() throws Exception {
        byte[] file = noise(10, 4);
        JsonObject beyond = piece(file, 0, 10);
        beyond.addProperty("bytes", 5);
        for (JsonObject body : List.of(EditorBench.json("{}"), EditorBench.json("{'archive':'???'}"), EditorBench.json("{'archive':'AAAA'}"), EditorBench.json("{'archive':'','more':1}"),
                EditorBench.json("{'sha256':'../a','bytes':1,'at':0,'data':'AA=='}"), archive(Map.of("../a", file)), beyond)) {
            assertEquals(body.toString(), EditorError.Code.INVALID_REQUEST, refused(body).code());
        }
        byte[] large = noise(EditorParts.PIECE + 1, 5);
        assertEquals(EditorError.Code.TOO_LARGE, refused(piece(large, 0, large.length)).code());
        assertFalse(Files.exists(folder.resolveSibling("a")));
    }

    @Test
    public void aPairingHoldsALimitedAmount() throws Exception {
        byte[] zeros = new byte[(int) EditorUploads.TOKEN_BYTES];
        uploads.take(TOKEN, archive(Map.of(EditorSnapshot.digest(zeros), zeros)));
        byte[] more = noise(10, 6);
        assertEquals(EditorError.Code.TOO_LARGE, refused(piece(more, 0, 10)).code());
        assertEquals(EditorError.Code.TOO_LARGE, refused(archive(Map.of(EditorSnapshot.digest(more), more))).code());
        uploads.applied(TOKEN, List.of(EditorSnapshot.digest(zeros)));
        uploads.take(TOKEN, piece(more, 0, 10));
    }

    @Test
    public void uploadsGoTenMinutesAfterTheLastOneAndWithTheirPairing() throws Exception {
        String hash = EditorBench.fixture("upload-answer").getAsJsonArray("held").get(0).getAsString();
        uploads.take(TOKEN, EditorBench.fixture("upload-archive"));
        clock.pass(EditorUploads.KEEP);
        uploads.sweep();
        assertTrue(uploads.find(TOKEN, hash).isPresent());
        clock.pass(EditorUploads.KEEP.plus(Duration.ofSeconds(1)));
        uploads.sweep();
        assertFalse(Files.exists(folder.resolve(TOKEN)));
        uploads.take(TOKEN, EditorBench.fixture("upload-archive"));
        uploads.ended(TOKEN);
        assertTrue(uploads.find(TOKEN, hash).isEmpty());
        uploads.take(TOKEN, EditorBench.fixture("upload-archive"));
        assertTrue("a start begins without uploads", new EditorUploads(folder, clock).find(TOKEN, hash).isEmpty());
    }
}
