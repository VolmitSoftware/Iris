package terrablender.core;

/** Stand-in with the names that {@code LandPlacement} looks for. */
public final class TerraBlender {
    public static final class Config {
        public int overworldRegionSize = 3;
    }

    public static final Config CONFIG = new Config();

    private TerraBlender() {
    }
}
