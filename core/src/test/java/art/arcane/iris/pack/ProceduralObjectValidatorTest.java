package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

public class ProceduralObjectValidatorTest {
    @Rule public TemporaryFolder pack = new TemporaryFolder();

    private void write(String path, String content) throws IOException {
        var file = pack.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private List<String> validate() {
        var errors = new ArrayList<String>();
        ProceduralObjectValidator.validate(pack.getRoot(), errors);
        return errors;
    }

    @Test
    public void checksMixedPoolsAndZeroBasedPinsWithoutLoadingBlocks() throws IOException {
        write("procedural/oak.json", """
                {"variants":2,"materials":[{"role":"wood","palette":"snippet/palette/oak"}],
                 "parts":[{"stem":{"length":[3,5]}}]}""");
        write("snippet/palette/oak.json", """
                {"palette":[{"block":"minecraft:oak_log"}]}""");
        write("biomes/hill.json", """
                {"proceduralObjects":{"recipes":[{"place":["tree","procedural/oak","procedural/oak#1"]}]}}""");
        assertTrue(validate().toString(), validate().isEmpty());
        for (String key : List.of("oak#2", "oak#-1", "oak#99", "oak#", "oak#01", "unknown")) {
            write("regions/test.json", """
                    {"objects":[{"place":["procedural/%s"]}]}""".formatted(key));
            assertTrue(key, validate().stream().anyMatch(message -> message.contains("invalid object procedural/" + key)));
        }
        write("objects/procedural/oak.iob", "");
        assertTrue(validate().stream().anyMatch(message -> message.contains("already names an .iob")));
    }

    @Test
    public void rejectsMissingRolesAmbiguousShapesAndExcessiveNesting() throws IOException {
        String recipe = """
                {"materials":[{"role":"wood"}],"parts":[%s]}""";
        String part = "{\"stem\":{}}";
        for (int i = 0; i < 25; i++) part = "{\"cluster\":{\"part\":" + part + "}}";
        for (String invalid : List.of(part, "{\"stem\":{},\"blob\":{}}", "{\"role\":\"rock\",\"blob\":{}}")) {
            write("procedural/invalid.json", recipe.formatted(invalid));
            assertTrue(validate().stream().anyMatch(message -> message.contains("procedural/invalid.json")));
        }
    }
}
