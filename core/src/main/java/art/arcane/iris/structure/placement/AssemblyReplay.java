package art.arcane.iris.structure.placement;


import java.util.List;

/**
 * The objects of a planned site in the order they were placed, with relative block coordinates and no references to live pack objects.
 *
 * @param refusals what was tried on the way and turned down, each once for every door and reason
 */
public record AssemblyReplay(List<Step> steps, String outcome, List<Refusal> refusals) {
    public record Footprint(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public static Footprint of(PlacedStructurePiece p) {
            return new Footprint(p.getMinX(), p.getMinY(), p.getMinZ(), p.getMaxX(), p.getMaxY(), p.getMaxZ());
        }
    }

    /** The middle of a door, at its lowest block, with the side it leads out of. */
    public record Door(int x, int y, int z, String side, String kind, int width, int height) {
    }

    /** @param door what the object was joined to; null for the first one and for layouts without doors */
    public record Step(String key, Door door, Footprint bounds) {
    }

    /**
     * @param placed how many objects stood when it was tried
     * @param door   what it was tried at; null for a start
     * @param bounds where it would have stood; null when it did not get that far
     */
    public record Refusal(int placed, String key, String reason, Door door, Footprint bounds) {
    }

    /** A number of pieces, as the outcome names it. */
    public static String counted(int pieces) {
        return pieces + (pieces == 1 ? " piece" : " pieces");
    }
}
