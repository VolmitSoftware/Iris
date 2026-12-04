package art.arcane.iris.pack.datapack;

import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class DatapackDirectoryHashTest extends DatapackIngestSupport {
    @Test
    public void hashCoversPathsKindsAndContentInRelativeOrder() throws Exception {
        File root = tree("hash-tree");

        assertEquals("a9f3336692db4194f684f266915652aec7a2759abd0a98e6738c44847f59fab2", DatapackOwnership.directoryHash(root));
    }

    @Test
    public void hashIgnoresTheOwnershipMarkerAndFinderMetadata() throws Exception {
        File plain = tree("hash-plain");
        File decorated = tree("hash-decorated");
        Files.writeString(new File(decorated, DatapackOwnership.OWNERSHIP_MARKER).toPath(), "{}", StandardCharsets.UTF_8);
        Files.writeString(new File(decorated, "data/.DS_Store").toPath(), "finder", StandardCharsets.UTF_8);

        assertEquals(DatapackOwnership.directoryHash(plain), DatapackOwnership.directoryHash(decorated));
    }

    @Test
    public void finderMetadataDirectoryIsSuspicious() throws Exception {
        File root = tree("hash-finder-directory");
        Path finder = new File(root, "data/.DS_Store").toPath();
        Files.createDirectory(finder);

        IOException rejected = assertThrows(IOException.class, () -> DatapackOwnership.directoryHash(root));

        assertEquals("Suspicious Finder metadata in datapack: " + finder.toAbsolutePath().normalize(), rejected.getMessage());
    }

    @Test
    public void symbolicLinksAreRejected() throws Exception {
        File root = tree("hash-link");
        Path link = new File(root, "data/link.json").toPath();
        try {
            Files.createSymbolicLink(link, new File(root, "pack.mcmeta").toPath());
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        IOException rejected = assertThrows(IOException.class, () -> DatapackOwnership.directoryHash(root));

        assertEquals("Datapack contains a symbolic link: " + link.toAbsolutePath().normalize(), rejected.getMessage());
    }

    private File tree(String name) throws Exception {
        File root = datapackDirectory(name);
        Path data = new File(root, "data").toPath();
        Files.createDirectories(data.resolve("iris/worldgen"));
        Files.createDirectories(data.resolve("empty"));
        Files.writeString(data.resolve("iris/worldgen/biome.json"), "{\"temperature\":0.5}", StandardCharsets.UTF_8);
        Files.write(data.resolve("iris/blob.bin"), new byte[]{0, 1, 2, (byte) 255});
        Files.writeString(data.resolve("Zeta.txt"), "upper", StandardCharsets.UTF_8);
        return root;
    }
}
