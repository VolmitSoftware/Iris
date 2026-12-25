package terrablender.core;

/** Stand-in with the names that {@code LandPlacement} looks for. */
public final class TerraBlender {
    public static final class Config {
        public int overworldRegionSize = 3;
        public int netherRegionSize = 2;
        public int endHighlandsBiomeSize = 4;
        public int endMidlandsBiomeSize = 4;
        public int endEdgeBiomeSize = 3;
        public int endIslandBiomeSize = 2;
    }

    public static final Config CONFIG = new Config();

    private TerraBlender() {
    }
}
