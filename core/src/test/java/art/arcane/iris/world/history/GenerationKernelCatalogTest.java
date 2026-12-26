package art.arcane.iris.world.history;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class GenerationKernelCatalogTest {
    @Test
    public void parsesMultipleKernelRegistrations() throws Exception {
        GenerationKernelCatalog.Catalog catalog = parse("current\t2\t3\t4\nkernel\t1\t7\nkernel\t2\t1\n");
        assertEquals(new GenerationKernelRegistry.Version(2, 3, 4), catalog.current());
        assertEquals(Map.of(1, 7, 2, 1), catalog.revisions());
    }

    @Test
    public void rejectsMissingCurrentDuplicateAndExecutableCatalogEntries() {
        assertThrows(IOException.class, () -> parse("current\t2\t1\t1\nkernel\t1\t1\n"));
        assertThrows(IOException.class, () -> parse("current\t1\t1\t1\nkernel\t1\t1\nkernel\t1\t2\n"));
        assertThrows(IOException.class, () -> parse("current\t1\t1\t1\nkernel\t1\t1\tfactory.Override\n"));
        assertThrows(IOException.class, () -> parse("current\t1\t1\t1\nkernel\t01\t1\n"));
        assertThrows(IOException.class, () -> parse("current\t1\t1\t1\nkernel\t1\n"));
        assertThrows(IOException.class, () -> parse("current\t1\t1\t1\nkernel\t1\t0\n"));
    }

    @Test
    public void installedCatalogUsesItsBuildFactoryAndAlgorithms() throws Exception {
        GenerationKernelRegistry registry = GenerationKernelCatalog.load();
        GenerationBuildRevision.Descriptor revision = GenerationBuildRevision.load(1);
        assertEquals("art.arcane.iris.world.history.GenerationKernelV1", revision.factoryClass());
        assertEquals(revision.fingerprint(), registry.select(new GenerationKernelRegistry.Version(1, 1, 1))
                .buildFingerprint());
        assertThrows(IOException.class, () -> registry.select(new GenerationKernelRegistry.Version(1, 2, 1)));
    }

    private static GenerationKernelCatalog.Catalog parse(String entries) throws IOException {
        return GenerationKernelCatalog.parse(("iris-generation-kernel-catalog-v1\n" + entries)
                .getBytes(StandardCharsets.UTF_8));
    }
}
