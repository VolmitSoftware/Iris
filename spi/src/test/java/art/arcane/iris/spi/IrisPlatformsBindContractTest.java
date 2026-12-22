package art.arcane.iris.spi;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class IrisPlatformsBindContractTest {
    @Before
    public void requireUnbound() {
        IrisPlatforms.unbind();
    }

    @After
    public void releaseBinding() {
        IrisPlatforms.unbind();
    }

    @Test
    public void unboundLookupsReportAbsenceInsteadOfImprovising() {
        assertFalse(IrisPlatforms.isBound());
        assertNull(IrisPlatforms.getOrNull());

        IllegalStateException failure = assertThrows(IllegalStateException.class, IrisPlatforms::get);

        assertTrue(failure.getMessage(), failure.getMessage().contains("No Iris platform is bound"));
    }

    @Test
    public void bindingIsVisibleThroughEveryAccessor() {
        IrisPlatform platform = new StubPlatform();

        IrisPlatforms.bind(platform);

        assertTrue(IrisPlatforms.isBound());
        assertSame(platform, IrisPlatforms.get());
        assertSame(platform, IrisPlatforms.getOrNull());
    }

    @Test
    public void rebindingTheSameInstanceIsAccepted() {
        IrisPlatform platform = new StubPlatform();

        IrisPlatforms.bind(platform);
        IrisPlatforms.bind(platform);

        assertSame(platform, IrisPlatforms.get());
    }

    @Test
    public void aSecondPlatformCannotDisplaceTheBoundOne() {
        IrisPlatform first = new StubPlatform();
        IrisPlatforms.bind(first);

        IllegalStateException failure = assertThrows(
                IllegalStateException.class, () -> IrisPlatforms.bind(new StubPlatform()));

        assertTrue(failure.getMessage(), failure.getMessage().contains("already bound"));
        assertSame(first, IrisPlatforms.get());
    }

    @Test
    public void unbindIsIdempotentAndClearsTheBinding() {
        IrisPlatforms.bind(new StubPlatform());

        IrisPlatforms.unbind();
        IrisPlatforms.unbind();

        assertFalse(IrisPlatforms.isBound());
        assertNull(IrisPlatforms.getOrNull());
    }

    @Test
    public void unbindingClearsTheOnceKeysSoLaterRunsWarnAgain() {
        IrisPlatforms.bind(new StubPlatform());
        assertTrue(IrisLogging.warnOnce("spi-contract-once", "first"));
        assertFalse(IrisLogging.warnOnce("spi-contract-once", "second"));

        IrisPlatforms.unbind();

        assertTrue(IrisLogging.warnOnce("spi-contract-once", "third"));
    }

    @Test
    public void versionNumbersKeepReleaseOrder() {
        List<String> releases = List.of("0.9.12", "4.1.10", "4.4.0", "4.4.1-SNAPSHOT", "4.10.0", "4.11.0",
                "5.0.0-26.1.2-26.4", "5.0.1", "41.0.0");
        int previous = 0;
        for (String release : releases) {
            int number = new StubPlatform(release).irisVersionNumber();
            assertTrue(release + " gave " + number + " after " + previous, number > previous);
            previous = number;
        }
        assertEquals(new StubPlatform("5").irisVersionNumber(), new StubPlatform("5.0.0-test").irisVersionNumber());
    }

    @Test
    public void malformedVersionsHaveNoNumber() {
        for (String version : List.of("", "development", "4..3", ".4.3.3", "4.3.3.", "4.3a.3-test", "4.3.3.1",
                "2147483648", "4.1000.0", "-SNAPSHOT")) {
            assertEquals(version, -1, new StubPlatform(version).irisVersionNumber());
        }
    }

    private static final class StubPlatform implements IrisPlatform {
        private final String irisVersion;

        private StubPlatform() {
            this("4.4.0");
        }

        private StubPlatform(String irisVersion) {
            this.irisVersion = irisVersion;
        }

        @Override
        public String platformName() {
            return "stub";
        }

        @Override
        public String minecraftVersion() {
            return "26.2";
        }

        @Override
        public PlatformRegistries registries() {
            throw new UnsupportedOperationException();
        }

        @Override
        public PlatformScheduler scheduler() {
            throw new UnsupportedOperationException();
        }

        @Override
        public PlatformStructureHooks structureHooks() {
            throw new UnsupportedOperationException();
        }

        @Override
        public PlatformBiomeWriter biomeWriter() {
            throw new UnsupportedOperationException();
        }

        @Override
        public VanillaDataSource vanillaData() {
            throw new UnsupportedOperationException();
        }

        @Override
        public File dataFolder() {
            throw new UnsupportedOperationException();
        }

        @Override
        public File dataFile(String... path) {
            throw new UnsupportedOperationException();
        }

        @Override
        public File pluginJar() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String irisVersion() {
            return irisVersion;
        }

        @Override
        public int minecraftVersionNumber() {
            return 0;
        }

        @Override
        public void callEvent(Object event) {
        }

        @Override
        public void dispatchConsoleCommand(String command) {
        }

        @Override
        public boolean spawnEntity(NativeWorld world, String entityKey, double x, double y, double z) {
            return false;
        }

        @Override
        public void log(LogLevel level, String message) {
        }

        @Override
        public void msg(String message) {
        }

        @Override
        public void reportError(Throwable error) {
        }
    }
}
