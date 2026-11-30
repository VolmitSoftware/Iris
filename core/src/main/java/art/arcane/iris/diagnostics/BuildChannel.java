package art.arcane.iris.diagnostics;

import art.arcane.iris.BuildConstants;

public enum BuildChannel {
    RELEASE,
    DEVELOPMENT;

    private static final String RELEASE_ENVIRONMENT = "production";
    private static final BuildChannel CURRENT = of(BuildConstants.ENVIRONMENT);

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
