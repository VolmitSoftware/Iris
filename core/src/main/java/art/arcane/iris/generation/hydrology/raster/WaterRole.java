package art.arcane.iris.generation.hydrology.raster;

public enum WaterRole {
    NONE(0),
    CHANNEL(1),
    BANK(2),
    SHORE(3),
    POND(4),
    POND_SHORE(5),
    DAM(6),
    MOUTH(7),
    CASCADE(8),
    WATERFALL(9),
    INLET(10);

    private final int code;

    WaterRole(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public boolean wet() {
        return switch (this) {
            case CHANNEL, POND, MOUTH, CASCADE, WATERFALL, INLET -> true;
            case NONE, BANK, SHORE, POND_SHORE, DAM -> false;
        };
    }

    /** Whether the role holds water or the shore that hugs it, as opposed to a dry bank or no water at all. */
    public boolean waterOrShore() {
        return switch (this) {
            case CHANNEL, POND, MOUTH, CASCADE, WATERFALL, INLET, SHORE, POND_SHORE, DAM -> true;
            case NONE, BANK -> false;
        };
    }

    /** Whether the role steps the water surface, so a flat object resting across it would float or bury. */
    public boolean breaksFlatWater() {
        return switch (this) {
            case DAM, CASCADE, WATERFALL -> true;
            case NONE, CHANNEL, BANK, SHORE, POND, POND_SHORE, MOUTH, INLET -> false;
        };
    }

    public boolean flowing() {
        return switch (this) {
            case CHANNEL, CASCADE, WATERFALL -> true;
            case NONE, BANK, SHORE, POND, POND_SHORE, DAM, MOUTH, INLET -> false;
        };
    }
}
