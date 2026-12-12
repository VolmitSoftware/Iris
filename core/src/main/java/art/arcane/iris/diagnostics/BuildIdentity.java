package art.arcane.iris.diagnostics;

import art.arcane.iris.BuildConstants;

/** Which source a jar was built from, as the splash and the build report name it. */
public record BuildIdentity(BuildChannel channel, String commit, String environment, String branch, boolean dirty) {
    private static final int SHORT_COMMIT_LENGTH = 7;
    private static final String DIRTY_MARK = "+dirty";

    public static BuildIdentity current() {
        return new BuildIdentity(BuildChannel.current(), BuildConstants.COMMIT, BuildConstants.ENVIRONMENT,
                BuildConstants.BRANCH, BuildConstants.DIRTY);
    }

    /** "df31f1e/production" on a release; on a development build the environment gives way to the dirty mark. */
    public String commitLabel() {
        String shortCommit = commit.length() > SHORT_COMMIT_LENGTH ? commit.substring(0, SHORT_COMMIT_LENGTH) : commit;
        if (!channel.isDevelopment()) {
            return shortCommit + "/" + environment;
        }
        return dirty ? shortCommit + DIRTY_MARK : shortCommit;
    }

    public boolean hasBranch() {
        return branch != null && !branch.isBlank();
    }
}
