package art.arcane.iris.structure.placement;


import java.util.List;

/** An offline assembly, with relative block coordinates and no references to live pack objects. */
public record AssemblyReplay(List<Step> steps, String outcome, int omitted) {
    public enum Action { CONNECT, PLACE, REJECT, FALLBACK, END }

    public record Footprint(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public static Footprint of(PlacedStructurePiece p) {
            return new Footprint(p.getMinX(), p.getMinY(), p.getMinZ(), p.getMaxX(), p.getMaxY(), p.getMaxZ());
        }
    }

    public record Socket(int x, int y, int z, String direction, String target, String pool) {}
    public record Step(Action action, String key, String reason, Socket socket, Footprint bounds) {}

    /** A number of pieces, as the outcome names it. */
    public static String counted(int pieces) {
        return pieces + (pieces == 1 ? " piece" : " pieces");
    }
}
