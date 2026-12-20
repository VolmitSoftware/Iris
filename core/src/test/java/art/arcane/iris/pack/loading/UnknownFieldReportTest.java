package art.arcane.iris.pack.loading;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class UnknownFieldReportTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @After public void close() {
        UnknownFieldReport.shutdown();
    }

    @Test
    public void authoringAndEpochCopiesShareAReport() throws Exception {
        File source = temp.newFolder("overworld");
        File saved = temp.newFolder("world", "iris", "generation", "epochs", "01", "pack");
        Files.writeString(saved.toPath().resolveSibling("epoch.json"),
                "{\"dimensionContract\":{\"dimensionKey\":\"overworld\"}}");
        synchronized (UnknownFieldReport.class) {
            for (File root : new File[]{source, saved}) {
                UnknownFieldReport.record(root, new File(root, "regions/main.json"), "region", "bioms", 9, "biomes");
            }
            var reports = UnknownFieldReport.drain();
            assertEquals(1, reports.size());
            String report = reports.getFirst();
            assertTrue(report.contains("overworld"));
            assertTrue(report.contains("regions/main.json:9"));
            assertTrue(report.contains("2 occurrences"));
            assertTrue(report.contains("Did you mean 'biomes'"));
            assertTrue(UnknownFieldReport.drain().isEmpty());
        }
    }

    @Test
    public void shutdownDrainsTheBatch() {
        UnknownFieldReport.record(null, new File("a.json"), "biome", "x", 0, null);
        UnknownFieldReport.shutdown();
        assertTrue(UnknownFieldReport.drain().isEmpty());
    }
}
