package art.arcane.iris.diagnostics;

import art.arcane.iris.BuildConstants;

public enum BuildChannel {
    RELEASE,
    DEVELOPMENT;

    private static final String RELEASE_ENVIRONMENT = "production";
    // TODO: enable once the release pipeline builds with -Prelease; until then every jar would read as a dev build.
    private static final boolean DEVELOPMENT_CHANNEL_ENABLED = false;
    private static final BuildChannel CURRENT = DEVELOPMENT_CHANNEL_ENABLED ? of(BuildConstants.ENVIRONMENT) : RELEASE;

    public static BuildChannel current() {
        return CURRENT;
    }

    static BuildChannel of(String environment) {
        return RELEASE_ENVIRONMENT.equals(environment) ? RELEASE : DEVELOPMENT;
    }

    public boolean isDevelopment() {
        return this == DEVELOPMENT;
    }
}
