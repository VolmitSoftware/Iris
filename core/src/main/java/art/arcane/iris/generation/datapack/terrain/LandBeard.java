package art.arcane.iris.generation.datapack.terrain;

import java.util.List;

/** What structures do to the ground around them. Boxes are in land Y. */
public record LandBeard(List<Piece> pieces, List<Junction> junctions) {
    public LandBeard {
        pieces = List.copyOf(pieces);
        junctions = List.copyOf(junctions);
    }

    /** The {@code terrain_adaptation} of a structure. */
    public enum Adjustment {
        NONE,
        BURY,
        BEARD_THIN,
        BEARD_BOX,
        ENCAPSULATE
    }

    /** @param groundDelta how far the ground of the piece lies above the bottom of its box */
    public record Piece(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, Adjustment adjustment, int groundDelta) {
    }

    public record Junction(int x, int groundY, int z) {
    }
}
