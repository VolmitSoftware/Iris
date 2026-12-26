package art.arcane.iris.generation.datapack.terrain;

/**
 * Where the blocks of one column go when its ground moves. Land, features and structures all use this one. The soil and
 * the rock under it move as one piece, and the depths become longer or shorter to make room.
 *
 * @param bottom the lowest Y of the land, which stays where it is
 * @param floor  the first free Y above the ground before the move
 * @param shift  how many blocks the ground moves up. It sinks at most until eight blocks of the depths are left
 */
public record ColumnMove(int bottom, int floor, int shift) {
    private static final int PIECE = 24;
    private static final int LEFT = 8;

    public ColumnMove {
        int depths = depths(bottom, floor);
        shift = Math.max(shift, Math.min(depths, LEFT) - depths);
    }

    /** How many blocks lie under the piece, which is not more than the upper half of the ground. */
    private static int depths(int bottom, int floor) {
        return Math.max(Math.max(floor - PIECE - bottom, floor - bottom >> 1), 0);
    }

    /** The first free Y above the ground after the move. */
    public int ground() {
        return floor + shift;
    }

    /**
     * The first free Y above everything after the move, where nothing but a fluid lies on the ground, as in bare columns.
     * A fluid keeps its height. {@link LandMover#surface} does the same for a finished chunk.
     *
     * @param landSurface the first free Y above everything before the move
     */
    public int surface(int landSurface) {
        return landSurface > floor ? Math.max(landSurface, ground()) : ground();
    }

    /** Where a block goes. Everything from 24 blocks below the ground upwards moves by the whole shift. */
    public int moved(int landY) {
        int depths = depths(bottom, floor);
        int above = landY - bottom;
        return above >= depths ? landY + shift : above < 0 ? landY : bottom + scaled(above, depths, depths + shift);
    }

    /** The land Y whose block is shown at a moved Y. */
    public int source(int movedY) {
        int depths = depths(bottom, floor);
        int above = movedY - bottom;
        if (above >= depths + shift) {
            return movedY - shift;
        }
        return above < 0 ? movedY : depths == 0 ? bottom : bottom + scaled(above, depths + shift, depths);
    }

    // Up and down use opposite rounding, so that one is the reverse of the other.
    private static int scaled(int block, int from, int to) {
        return to >= from ? block * to / from : ((block + 1) * to + from - 1) / from - 1;
    }
}
