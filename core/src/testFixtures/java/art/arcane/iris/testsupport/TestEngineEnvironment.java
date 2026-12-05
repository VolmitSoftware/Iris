package art.arcane.iris.testsupport;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineEnvironment;
import art.arcane.iris.generation.runtime.EngineServices;
import art.arcane.iris.platform.LiveEngineEnvironment;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformSource;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * Engine environments for tests.
 * <p>
 * {@link #of(IrisPlatform)} hands an engine its settings and platform directly, with a bare services mock that a test
 * stubs when it exercises one. {@link #withLiveEnvironment(Engine)} serves engine doubles in tests that set up the
 * process-wide settings, platform binding and services themselves.
 */
public final class TestEngineEnvironment {
    private TestEngineEnvironment() {
    }

    public static EngineEnvironment of(IrisPlatform platform) {
        return of(new IrisSettings(), platform);
    }

    public static EngineEnvironment of(IrisSettings settings, IrisPlatform platform) {
        return new EngineEnvironment(() -> settings, PlatformSource.of(platform), mock(EngineServices.class));
    }

    public static <T extends Engine> T withEnvironment(T engine, EngineEnvironment environment) {
        lenient().doReturn(environment).when(engine).getEnvironment();
        return engine;
    }

    public static <T extends Engine> T withLiveEnvironment(T engine) {
        return withEnvironment(engine, LiveEngineEnvironment.create());
    }

    /**
     * Like {@link #withLiveEnvironment(Engine)}, except that the engine reads {@code settings} instead of the
     * process-wide settings.
     */
    public static <T extends Engine> T withLiveEnvironment(T engine, IrisSettings settings) {
        EngineEnvironment live = LiveEngineEnvironment.create();
        return withEnvironment(engine, new EngineEnvironment(() -> settings, live.platform(), live.services()));
    }
}
