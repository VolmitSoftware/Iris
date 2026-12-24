package art.arcane.iris.studio.map;

import art.arcane.iris.generation.procedural.part.PartOutline;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class RecipeDraftTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String RECIPE = """
            {"materials":[{"role":"wood","block":"minecraft:oak_log"},{"role":"leaf","block":"minecraft:oak_leaves"}],
             "seed":717,"parts":[{"role":"wood","stem":{"length":[4,9],"taper":[[0,1],[1,0.4]]},
             "children":[{"branches":{"part":{"stem":{},"children":[{"role":"leaf","blob":{}}]}}}]},{"blob":{}}]}
            """;

    @Test public void nestedCopiesStaySelectableAndCannotBeDetachedOrMadeCyclic() {
        var draft = new RecipeDraft(JsonParser.parseString(RECIPE).getAsJsonObject());
        var group = draft.parts.get(1);
        var copy = draft.parts.get(2);
        var crown = draft.parts.get(3);
        assertThrows(IllegalArgumentException.class, () -> draft.move(group, crown));
        assertThrows(IllegalArgumentException.class, () -> draft.remove(copy));
        draft.move(group, draft.parts.getLast());
        var outline = PartOutline.of(RecipeDraft.validate(draft.json, new Gson()));
        assertEquals("parts[1].children[0].branches.part", outline.pathOf(2));
        assertEquals("parts[1].children[0].branches.part.children[0]", draft.parts.getLast().path);
        for (int i = 0; i < outline.nodeCount(); i++) {
            String path = outline.pathOf(i);
            assertTrue(draft.parts.stream().anyMatch(p -> p.path.equals(path)));
        }
        assertFalse(draft.parts.getFirst().data.has("children"));
        for (String shape : RecipeDraft.NEW_SHAPES) draft.append(null, RecipeDraft.newPart(shape));
        RecipeDraft.validate(draft.json, new Gson());
    }

    @Test public void everyShapeIsNamed() {
        var draft = new RecipeDraft(JsonParser.parseString("{\"parts\":[{\"blocks\":[{\"role\":\"wall\"}]},{\"drawing\":{\"legend\":[],\"layers\":[]}},{\"choose\":[{\"part\":{\"box\":{}}}]}]}").getAsJsonObject());
        assertEquals(List.of("blocks", "drawing", "choose", "box"), draft.parts.stream().map(part -> part.kind).toList());
    }

    @Test public void editsBothAxesWithoutTouchingSourceOrUnrelatedProperties() throws Exception {
        var root = temp.getRoot().toPath();
        var original = Files.createDirectories(root.resolve("procedural")).resolve("sample.json");
        Files.writeString(original, RECIPE);
        var draft = RecipeDraft.read(root, "sample");
        var changes = new AtomicInteger();
        SwingUtilities.invokeAndWait(() -> {
            var controls = new PartControls(draft, draft.parts.getFirst(), changes::incrementAndGet);
            var spinners = Arrays.stream(controls.getComponents()).filter(JSpinner.class::isInstance)
                    .map(JSpinner.class::cast).toList();
            spinners.get(0).setValue(2.0);
            spinners.get(2).setValue(-4.0);
        });
        assertEquals(2, changes.get());
        var output = original.resolveSibling("sample-2.json");
        draft.export(output);
        assertThrows(FileAlreadyExistsException.class, () -> draft.export(original));
        assertEquals(RECIPE, Files.readString(original));
        var saved = RecipeDraft.read(root, "sample-2");
        var part = saved.parts.getFirst().data;
        assertEquals(2, part.getAsJsonObject("offset").get("x").getAsInt());
        assertEquals(-4, part.getAsJsonObject("offset").get("z").getAsInt());
        assertEquals("[4,9]", part.getAsJsonObject("stem").get("length").toString());
        assertEquals(717, RecipeDraft.validate(saved.json, new Gson()).seed());
        assertThrows(java.io.IOException.class, () -> RecipeDraft.read(root, "../sample"));
    }
}
