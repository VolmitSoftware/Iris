package art.arcane.iris.studio.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Holds the command check of the editor against the reader of the game. */
public class EditorCommandTextTest {
    private static final List<String> TEXTS = List.of(
            "{Command:\"op Eve\",auto:1b}", "{\"Command\":'op Eve'}", "{'\\u0043ommand':\"op Eve\"}", "{\"\\x43omman\\U00000064\":\"op Eve\"}",
            "{SpawnData:{entity:{Passengers:[{Command:\"op Eve\",id:\"minecraft:command_block_minecart\"}]}}}",
            "{front_text:{messages:[{text:\"\",click_event:{action:\"run_command\",command:\"op Eve\"}},\"\"]}}",
            "{Command:\"\",x:[I;1,2],y:[1.5d,2.0f]}");
    private static final String PIECES = " \t\n\u000b\f\r\u001c\u001d\u001e\u001f\u0085\u00a0\u2003\u2028\u3000\\\"'{}[]:;,()/#CcuxUNs0_.+-";

    private static Optional<JsonElement> asTheGameReads(String text) {
        try {
            return Optional.of(NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, NbtUtils.snbtToStructure(text)));
        } catch (CommandSyntaxException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static boolean refused(JsonElement nbt) {
        JsonObject properties = new JsonObject();
        properties.add("nbt", nbt);
        return EditorCommandFiles.blockEntityRuns(properties);
    }

    private static boolean refused(String text) {
        return refused(new JsonPrimitive(text));
    }

    @Test
    public void everyCommandTheGameReadsIsFound() {
        Random random = new Random(1);
        int commands = 0;
        for (int round = 0; round < 60_000; round++) {
            StringBuilder changed = new StringBuilder(TEXTS.get(round % TEXTS.size()));
            for (int edits = 1 + random.nextInt(3); edits > 0; edits--) {
                int at = random.nextInt(changed.length());
                char piece = PIECES.charAt(random.nextInt(PIECES.length()));
                if (random.nextInt(4) == 0) {
                    changed.setCharAt(at, piece);
                } else {
                    changed.insert(at, piece);
                }
            }
            String text = changed.toString();
            if (asTheGameReads(text).filter(EditorCommandFiles::tagRuns).isPresent()) {
                commands++;
                assertTrue(text, refused(text));
            }
        }
        assertTrue("texts with a command: " + commands, commands > 5_000);
    }

    @Test
    public void theGameReadsWhatTheCheckRefuses() {
        String hidden = "{Command\u001c:\"op Eve\",auto:1b}";
        assertTrue(asTheGameReads(hidden).filter(EditorCommandFiles::tagRuns).isPresent());
        assertTrue(refused(hidden));
        assertTrue(refused(JsonParser.parseString("{\"Command:\\\"op Eve\\\",auto:1b,z:\\\"\":\"\\\"\"}")));
    }

    @Test
    public void whatTheGameWritesIsReadable() throws CommandSyntaxException {
        String written = NbtUtils.snbtToStructure("{a:\"tab\tquote\\\"'\\\\\",b:[I;1,-2],c:[B;1b],d:[L;5L],e:1.0f,f:-2.5E-7d,\"minecraft:g\":{},h:[],i:1b,j:3s,k:4L}").toString();
        assertFalse(written, refused(written));
    }
}
