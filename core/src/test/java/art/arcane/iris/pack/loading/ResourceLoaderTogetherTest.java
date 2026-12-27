package art.arcane.iris.pack.loading;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ResourceLoaderTogetherTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private IrisSettings previousSettings;
    private File pack;
    private IrisData data;

    @Before
    public void createPack() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        pack = temporary.newFolder("pack");
        File folder = new File(pack, "things");
        assertTrue(folder.mkdirs());
        for (int index = 0; index < 40; index++) {
            Files.writeString(new File(folder, "thing-" + index + ".json").toPath(), "{}");
        }
        data = mock(IrisData.class);
        when(data.getDataFolder()).thenReturn(pack);
    }

    @After
    public void restoreSettings() {
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void everyFileIsReadOnceAndTheListKeepsItsOrder() {
        ThingLoader loader = new ThingLoader(pack, data);
        String[] keys = loader.getPossibleKeys();

        KList<Thing> together = loader.loadAll(keys);

        assertEquals(40, together.size());
        assertEquals(List.of(keys), together.stream().map(IrisRegistrant::getLoadKey).toList());
        assertTrue(loader.reads.values().stream().allMatch(reads -> reads.get() == 1));
        loader.loadTogether(List.of(keys));
        assertTrue(loader.reads.values().stream().allMatch(reads -> reads.get() == 1));
    }

    @Test(timeout = 15000)
    public void filesAreReadSideBySide() {
        ThingLoader loader = new ThingLoader(pack, data);
        loader.together = new CountDownLatch(2);

        loader.loadTogether(List.of("thing-1", "thing-2"));

        assertEquals(0L, loader.together.getCount());
    }

    @Test
    public void aFileThatFailsIsReportedWhereItIsAskedFor() {
        ThingLoader loader = new ThingLoader(pack, data);
        loader.broken = "thing-7";

        loader.loadTogether(List.of("thing-6", "thing-7", "thing-8"));

        assertEquals("thing-6", loader.load("thing-6").getLoadKey());
        assertThrows(IllegalStateException.class, () -> loader.load("thing-7"));
        assertEquals("thing-8", loader.load("thing-8").getLoadKey());
    }

    private static final class ThingLoader extends ResourceLoader<Thing> {
        private final ConcurrentMap<String, AtomicInteger> reads = new ConcurrentHashMap<>();
        private volatile CountDownLatch together;
        private volatile String broken;

        private ThingLoader(File root, IrisData data) {
            super(root, data, "things", "Thing", Thing.class, new Options(64, false, true));
        }

        @Override
        protected Thing loadFile(File file, String name) {
            if (name.equals(broken)) {
                throw new IllegalStateException("Broken file " + name);
            }
            reads.computeIfAbsent(name, key -> new AtomicInteger()).incrementAndGet();
            CountDownLatch waiting = together;
            if (waiting != null) {
                waiting.countDown();
                try {
                    assertTrue(waiting.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException failure) {
                    throw new IllegalStateException(failure);
                }
            }
            Thing thing = new Thing();
            thing.setLoadKey(name);
            return thing;
        }
    }

    public static final class Thing extends IrisRegistrant {
        @Override
        public String getFolderName() {
            return "things";
        }

        @Override
        public String getTypeName() {
            return "Thing";
        }
    }
}
