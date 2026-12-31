package art.arcane.iris.pack.loading;

import art.arcane.iris.generation.runtime.MeteredCache;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class IrisDataDatapackCompilerCacheTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private IrisData runtimeData;
    private IrisData compilerData;

    @Before
    public void registerPreservationService() {
        IrisServices.register(PreservationRegistry.class, new NoOpPreservationRegistry());
    }

    @After
    public void closeDataAndServices() {
        if (compilerData != null) {
            compilerData.close();
        }
        if (runtimeData != null) {
            runtimeData.close();
        }
        IrisServices.remove(PreservationRegistry.class);
    }

    @Test
    public void resourceKeysKeepNestedNamesAndRefreshAfterAnEdit() throws Exception {
        File directory = temporaryFolder.newFolder("pack");
        var nested = Files.createDirectories(directory.toPath().resolve("biomes/rocky hills"));
        Files.writeString(nested.resolve("peak #1.json"), "{}");
        Files.writeString(nested.resolve("peak.test.json"), "{}");
        Files.writeString(nested.resolve("notes.txt"), "");
        Files.createSymbolicLink(nested.resolve("back"), nested.getParent());
        compilerData = IrisData.openDatapackCompiler(directory);
        var biomes = compilerData.getBiomeLoader();
        assertEquals(Set.of("rocky hills/peak #1", "rocky hills/peak.test"), Set.of(biomes.getPossibleKeys()));
        Files.delete(nested.resolve("peak.test.json"));
        biomes.clearList();
        assertEquals(Set.of("rocky hills/peak #1"), Set.of(biomes.getPossibleKeys()));
    }

    @Test
    public void closingCompilerDoesNotEvictRuntimeDataForSameDirectory() throws Exception {
        File packDirectory = temporaryFolder.newFolder("pack");
        runtimeData = IrisData.get(packDirectory);
        compilerData = IrisData.openDatapackCompiler(packDirectory);

        compilerData.close();
        compilerData = null;

        assertSame(runtimeData, IrisData.getLoaded(packDirectory).orElseThrow());
    }

    private static final class NoOpPreservationRegistry implements PreservationRegistry {
        @Override
        public void register(Thread thread) {
        }

        @Override
        public void register(ExecutorService service) {
        }

        @Override
        public void registerCache(MeteredCache cache) {
        }

        @Override
        public void dereference() {
        }
    }
}
