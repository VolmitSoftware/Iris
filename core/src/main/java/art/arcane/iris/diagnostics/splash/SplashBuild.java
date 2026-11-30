package art.arcane.iris.diagnostics.splash;

import art.arcane.iris.BuildConstants;
import art.arcane.iris.diagnostics.BuildChannel;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** What the splash says about the build it is running from. */
public record SplashBuild(BuildChannel channel, String commit, String environment, String branch, boolean dirty,
                          Optional<Duration> age) {
    public static SplashBuild current() {
        return new SplashBuild(BuildChannel.current(), BuildConstants.COMMIT, BuildConstants.ENVIRONMENT,
                BuildConstants.BRANCH, BuildConstants.DIRTY, jarAge());
    }

    public boolean hasBranch() {
        return branch != null && !branch.isBlank();
    }

    /** The jar's modification time stands in for the build time, so no timestamp has to be compiled in. */
    private static Optional<Duration> jarAge() {
        try {
            CodeSource source = SplashBuild.class.getProtectionDomain().getCodeSource();
            URL location = source == null ? null : source.getLocation();
            if (location == null) {
                return Optional.empty();
            }
            Path jar = Path.of(location.toURI());
            if (!Files.isRegularFile(jar)) {
                return Optional.empty();
            }
            Instant built = Files.getLastModifiedTime(jar).toInstant();
            return Optional.of(Duration.between(built, Instant.now()));
        } catch (Exception unresolvable) {
            return Optional.empty();
        }
    }
}
