package art.arcane.iris.testsupport;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.LogLevel;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * Records what the code under test logs and reports through {@code IrisLogging}. The facade hands every line and
 * every error report to the bound platform, so the capture binds a mock platform that records both and unbinds it
 * when the test ends, either as a rule ({@link #install()}) or for one block ({@link #open()}). A block opened while
 * another platform is bound, as in a loader's test run, sets that platform aside and binds it again on close. A test
 * that needs more from the platform stubs {@link #platform()}.
 */
public final class LogCapture implements TestRule, AutoCloseable {
    private final List<Line> lines = new CopyOnWriteArrayList<>();
    private final List<Report> reports = new CopyOnWriteArrayList<>();
    private IrisPlatform platform;
    private IrisPlatform displaced;

    private LogCapture() {
    }

    public static LogCapture install() {
        return new LogCapture();
    }

    public static LogCapture open() {
        LogCapture capture = new LogCapture();
        capture.displaced = IrisPlatforms.getOrNull();
        IrisPlatforms.unbind();
        capture.bindRecordingPlatform();
        return capture;
    }

    public IrisPlatform platform() {
        if (platform == null) {
            throw new IllegalStateException("The log capture rule is not active");
        }

        return platform;
    }

    public List<Line> lines() {
        return List.copyOf(lines);
    }

    public List<String> messages(LogLevel level) {
        return lines.stream().filter(line -> line.level() == level).map(Line::message).toList();
    }

    public boolean logged(LogLevel level, String fragment) {
        return lines.stream().anyMatch(line -> line.level() == level && line.message().contains(fragment));
    }

    public List<Report> reports() {
        return List.copyOf(reports);
    }

    public boolean reported(Throwable error) {
        return reports.stream().anyMatch(report -> report.error() == error);
    }

    public boolean reported(String contextFragment, Throwable error) {
        return reports.stream().anyMatch(report -> report.error() == error
                && report.context() != null
                && report.context().contains(contextFragment));
    }

    public void assertNothingLogged() {
        if (!lines.isEmpty() || !reports.isEmpty()) {
            throw new AssertionError("Expected no log output but got " + lines + " and reports " + reports);
        }
    }

    public void assertOnlyReported(Throwable error) {
        assertOnly(new Report(null, error), report -> report.error() == error);
    }

    public void assertOnlyReported(String contextFragment, Throwable error) {
        assertOnly(new Report(contextFragment, error), report -> report.error() == error
                && report.context() != null
                && report.context().contains(contextFragment));
    }

    @Override
    public void close() {
        release();
        restoreDisplacedPlatform();
    }

    private void restoreDisplacedPlatform() {
        if (displaced == null) {
            return;
        }

        IrisPlatforms.bind(displaced);
        displaced = null;
    }

    @Override
    public Statement apply(Statement base, Description description) {
        String scope = description.getDisplayName();

        return new Statement() {
            @Override
            public void evaluate() throws Throwable {
                PlatformLeakGuard.requireClean(scope, "start");
                bindRecordingPlatform();

                try {
                    base.evaluate();
                } finally {
                    release();
                    PlatformLeakGuard.requireClean(scope, "end");
                }
            }
        };
    }

    private void assertOnly(Report expected, Predicate<Report> matches) {
        if (!lines.isEmpty() || reports.size() != 1 || !matches.test(reports.getFirst())) {
            throw new AssertionError("Expected only the report " + expected + " but got " + lines + " and reports "
                    + reports);
        }
    }

    private void release() {
        IrisPlatforms.unbind();
        platform = null;
        lines.clear();
        reports.clear();
    }

    private void bindRecordingPlatform() {
        platform = mock(IrisPlatform.class);
        doAnswer(invocation -> lines.add(new Line(invocation.getArgument(0), invocation.getArgument(1))))
                .when(platform).log(nullable(LogLevel.class), nullable(String.class));
        doAnswer(invocation -> reports.add(new Report(null, invocation.getArgument(0))))
                .when(platform).reportError(nullable(Throwable.class));
        doAnswer(invocation -> reports.add(new Report(invocation.getArgument(0), invocation.getArgument(1))))
                .when(platform).reportError(nullable(String.class), nullable(Throwable.class));
        IrisPlatforms.bind(platform);
    }

    public record Line(LogLevel level, String message) {
    }

    /** One error report; {@code context} is null when the error was reported without one. */
    public record Report(String context, Throwable error) {
    }
}
