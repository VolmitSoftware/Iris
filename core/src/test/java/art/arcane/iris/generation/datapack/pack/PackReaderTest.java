package art.arcane.iris.generation.datapack.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class PackReaderTest {
    private static final String META = """
            {"pack": {"min_format": 121, "max_format": 129}, "overlays": {"entries": [
                {"min_format": 121, "max_format": 121, "directory": "old"},
                {"min_format": 129, "max_format": 129, "directory": "first"},
                {"min_format": 129, "max_format": 129, "directory": "second"}]}}
            """;
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aFolderAndItsArchiveGiveTheSameFiles() throws IOException {
        Map<String, String> files = files("");
        Path directory = folder.newFolder("pack").toPath();
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path target = directory.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue());
        }

        check(PackReader.read(directory));
        check(PackReader.read(archive("plain.zip", files)));
        check(PackReader.read(archive("wrapped.zip", files("Some Pack 1.0/"))));
    }

    @Test
    public void aPackWithoutMetadataIsRefused() throws IOException {
        Path archive = archive("none.zip", Map.of("data/a/worldgen/noise/b.json", "1"));

        assertThrows(DatapackException.class, () -> PackReader.read(archive));
    }

    private static void check(PackFiles pack) {
        assertEquals(PackFormat.of(129), pack.format());
        assertEquals(Set.of("data/a/worldgen/noise/base.json", "data/a/worldgen/noise/one.json", "data/a/worldgen/noise/two.json",
                "data/a/dimension/x.json", "data/a/iris/biome_placement/x.json"), pack.files().keySet());
        PackStack stack = new PackStack(List.of(pack));
        assertEquals(0, stack.get("worldgen/noise", "a:base").json().asInt());
        assertEquals(1, stack.get("worldgen/noise", "a:one").json().asInt());
        assertEquals(2, stack.get("worldgen/noise", "a:two").json().asInt());
    }

    private static Map<String, String> files(String top) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(top + "second/data/a/worldgen/noise/two.json", "2");
        files.put(top + "first/data/a/worldgen/noise/one.json", "1");
        files.put(top + "first/data/a/worldgen/noise/two.json", "1");
        files.put(top + "old/data/a/worldgen/noise/base.json", "9");
        files.put(top + "data/a/worldgen/noise/base.json", "0");
        files.put(top + "data/a/worldgen/noise/one.json", "0");
        files.put(top + "data/a/dimension/x.json", "{}");
        files.put(top + "data/a/iris/biome_placement/x.json", "{}");
        files.put(top + "data/a/iris/other/x.json", "{}");
        files.put(top + "data/a/function/x.mcfunction", "say hi");
        files.put(top + "readme.json", "{}");
        files.put(top + "pack.mcmeta", META);
        return files;
    }

    private Path archive(String name, Map<String, String> files) throws IOException {
        Path archive = folder.newFile(name).toPath();
        try (OutputStream stream = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(stream)) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return archive;
    }
}
