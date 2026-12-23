package art.arcane.iris.generation.decoration;

/** The direction from an open cave block to the wall beside it. */
public enum WallSide {
    NORTH("north", 0, -1),
    EAST("east", 1, 0),
    SOUTH("south", 0, 1),
    WEST("west", -1, 0);

    static final WallSide[] ALL = values();

    private final String direction;
    private final int offsetX;
    private final int offsetZ;

    WallSide(String direction, int offsetX, int offsetZ) {
        this.direction = direction;
        this.offsetX = offsetX;
        this.offsetZ = offsetZ;
    }

    /** The name block properties use for this direction. */
    public String direction() {
        return direction;
    }

    public int offsetX() {
        return offsetX;
    }

    public int offsetZ() {
        return offsetZ;
    }

    public WallSide opposite() {
        return ALL[ordinal() ^ 2];
    }

    /** This side as a flag, for several sides in one int. */
    public int bit() {
        return 1 << ordinal();
    }
}
