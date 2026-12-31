package art.arcane.iris;

// The constants are replaced before compilation
public interface BuildConstants {
    String VERSION = "${version}";
    String ENVIRONMENT = "${environment}";
    String COMMIT = "${commit}";
    String BRANCH = "${branch}";
    String WORKTREE = "${dirty}";
    String MINECRAFT_VERSION = "${minecraftVersion}";

    static String revisionLabel() {
        String commit = COMMIT;
        int length = commit.startsWith("source-") ? 15 : 8;
        return commit.substring(0, Math.min(commit.length(), length))
                + ("dirty".equals(WORKTREE) ? "+dirty" : "");
    }
}
