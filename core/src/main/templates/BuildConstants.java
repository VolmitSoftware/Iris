package art.arcane.iris;

// The constants are replaced before compilation
public interface BuildConstants {
    String ENVIRONMENT = "${environment}";
    String COMMIT = "${commit}";
    String BRANCH = "${branch}";
    String WORKTREE = "${dirty}";
    String MINECRAFT_VERSION = "${minecraftVersion}";
}