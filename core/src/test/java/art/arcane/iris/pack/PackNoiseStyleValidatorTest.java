package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackNoiseStyleValidatorTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void namesEveryFileThatUsesAnUnknownStyle() throws IOException {
        File pack = temporaryFolder.newFolder();
        write(pack, "generators/hills.json", "{\"composite\":[{\"style\":{\"style\":\"IRIS_THICK\",\"zoom\":2}}]}");
        write(pack, "biomes/plains.json", """
                {"layers":[{"style":{"style":"SIMPLEX","fracture":{"style":"IRIS_THICK","multiplier":4}}}],
                 "decorators":[{"style":{"style":"STATIC_BICUBIC"}}]}
                """);

        assertEquals(List.of(
                "Noise style IRIS_THICK does not exist. Update the pack or choose another style in: biomes/plains.json, generators/hills.json.",
                "Noise style STATIC_BICUBIC does not exist. Update the pack or choose another style in: biomes/plains.json."
        ), PackNoiseStyleValidator.validate(pack));
    }

    @Test
    public void readsStyleSnippetsAndModReplacers() throws IOException {
        File pack = temporaryFolder.newFolder();
        write(pack, "snippet/style/warp.json", "{\"style\":\"GLOB_THIN\"}");
        write(pack, "mods/season.json", "{\"styleReplacers\":[{\"find\":\"GLOB_THIN\",\"replace\":{\"style\":\"GLOB\"}}]}");

        List<String> errors = PackNoiseStyleValidator.validate(pack);
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().endsWith("in: mods/season.json, snippet/style/warp.json."));
    }

    @Test
    public void shortensLongLists() throws IOException {
        File pack = temporaryFolder.newFolder();
        for (int i = 10; i < 25; i++) {
            write(pack, "generators/g" + i + ".json", "{\"composite\":[{\"style\":{\"style\":\"IRIS_THICK\"}}]}");
        }

        List<String> errors = PackNoiseStyleValidator.validate(pack);
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().endsWith("generators/g14.json and 10 more files."));
    }

    @Test
    public void leavesKnownStylesReferencesAndOtherStylesAlone() throws IOException {
        File pack = temporaryFolder.newFolder();
        write(pack, "generators/hills.json", "{\"composite\":[{\"style\":{\"style\":\"RANGES\"}},{\"style\":\"snippet/style/warp\"}]}");
        write(pack, "structures/crypt.json", "{\"dungeon\":{\"corridors\":[{\"style\":\"VAULT\"}]}}");
        write(pack, "entities/sign.json", "{\"name\":\"sign\",\"style\":\"BOLD\"}");

        assertEquals(List.of(), PackNoiseStyleValidator.validate(pack));
    }

    private static void write(File pack, String relative, String json) throws IOException {
        Path file = pack.toPath().resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json, StandardCharsets.UTF_8);
    }
}
