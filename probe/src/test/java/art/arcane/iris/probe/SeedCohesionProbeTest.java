package art.arcane.iris.probe;

import art.arcane.iris.testsupport.IrisRuntimeState;
import org.junit.AfterClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

public final class SeedCohesionProbeTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @AfterClass
    public static void releaseRuntime() {
        IrisRuntimeState.reset();
    }

    @Test
    public void linkedPackInputsAreCopiedIntoAnIndependentWorkspace() throws Exception {
        URL resource = SeedCohesionProbeTest.class.getResource("/seed-cohesion");
        assertNotNull(resource);
        Path source = Path.of(resource.toURI());
        Path link = temporary.getRoot().toPath().resolve("linked-pack");
        Files.createSymbolicLink(link, source);
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(
                link.toFile(), "cohesion", "[seed-cohesion-copy]")) {
            Path copy = workspace.pack().toPath();
            assertFalse(Files.isSymbolicLink(copy));
            assertFalse(Files.isSameFile(source, copy));
            assertEquals(Files.readString(source.resolve("dimensions/cohesion.json")),
                    Files.readString(copy.resolve("dimensions/cohesion.json")));
        }
    }

    @Test(timeout = 180_000L)
    public void completeChunksRemainStableAcrossSeedOrderThreadsAndRestarts() throws Exception {
        GenerationOrderProbe.AggregateSignature first = generate(1337L, false);
        GenerationOrderProbe.AggregateSignature parallel = generate(1337L, true);
        GenerationOrderProbe.AggregateSignature alternate = generate(-8675309L, true);
        GenerationOrderProbe.AggregateSignature restarted = generate(1337L, true);
        assertEquals(first, parallel);
        assertEquals(first, restarted);
        assertNotEquals(first.blocks(), alternate.blocks());
        assertEquals(new GenerationOrderProbe.AggregateSignature(
                "37fed7fb4dfcb1dfff81771ca60c63719be7200c709d4731914432a1ae04e450",
                "0f54e6504dc0b66b3c0d9b9cc4406a07a63d14e5eba4c30db7c3d7f74a5d61c7",
                "2570b8ef1966c12610c4f27de38c52b6ec80adb8596a9c3baf3d6c6cc7694ea5"), first);
        assertEquals(new GenerationOrderProbe.AggregateSignature(
                "65315169f5b7cbf45c7420caa040eb1622109aa01b61ce59e85375b38dc0b54e",
                "0f54e6504dc0b66b3c0d9b9cc4406a07a63d14e5eba4c30db7c3d7f74a5d61c7",
                "25d513776c3750f29b1695ad0953b16602454f01bb5c65f3b77b8c2aab3c795e"), alternate);
    }

    private static GenerationOrderProbe.AggregateSignature generate(long seed, boolean multicore) throws Exception {
        URL resource = SeedCohesionProbeTest.class.getResource("/seed-cohesion");
        assertNotNull(resource);
        File pack = new File(resource.toURI());
        GenerationOrderProbe.ProbeConfiguration configuration = new GenerationOrderProbe.ProbeConfiguration(
                pack, "cohesion", seed, -1, 1, -1, 1, 4, 91L, multicore, false);
        GenerationOrderProbe.ProbeResult result = GenerationOrderProbe.run(configuration);
        assertEquals("PASS", result.status());
        return result.signature();
    }
}
