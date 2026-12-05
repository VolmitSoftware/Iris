package art.arcane.iris.generation.hydrology.grid;

/** Where a planner's sites sit on a lattice of {@code spacing} blocks: a hashed target per site and the cells it covers. */
public final class SiteLattice {
    private SiteLattice() {
    }

    public static Target target(long seed, long saltX, long saltZ, int siteX, int siteZ, int spacing) {
        double targetX = (siteX + CellHash.unit(CellHash.mix(seed, saltX, siteX, siteZ))) * spacing;
        double targetZ = (siteZ + CellHash.unit(CellHash.mix(seed, saltZ, siteX, siteZ))) * spacing;
        return new Target(targetX, targetZ);
    }

    /** Whether the site is dropped to bring the planner's sites down to {@code density}. */
    public static boolean thinnedOut(long seed, long salt, int siteX, int siteZ, float density) {
        return density < 1f && CellHash.unit(CellHash.mix(seed, salt, siteX, siteZ)) >= density;
    }

    /** The coarse cells of {@code cell} blocks whose corners lie inside the site's square. */
    public static Cells cells(int siteX, int siteZ, int spacing, int cell) {
        int firstX = Math.ceilDiv(siteX * spacing, cell) * cell;
        int firstZ = Math.ceilDiv(siteZ * spacing, cell) * cell;
        int countX = Math.ceilDiv((siteX + 1) * spacing - firstX, cell);
        int countZ = Math.ceilDiv((siteZ + 1) * spacing - firstZ, cell);
        return new Cells(firstX, firstZ, countX, countZ);
    }

    public record Target(double x, double z) {
    }

    public record Cells(int firstX, int firstZ, int countX, int countZ) {
    }
}
