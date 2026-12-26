package art.arcane.iris.generation.hydrology.grid;

public final class HydrologySampleBuffer {
    public static final byte ALLOW_STREAMS = 1;
    public static final byte ALLOW_PONDS = 2;
    /** The point lies in {@link ClosedGround}. */
    public static final byte CLOSED = 4;

    private final float[] height;
    private final boolean[] ocean;
    private final float[] rainfall;
    private final float[] pondDensity;
    private final float[] wetness;
    private final boolean[] climateZoned;
    private final byte[] permission;
    private final String[] fluidProfile;

    public HydrologySampleBuffer(int capacity) {
        if (capacity < 0) {
            throw new IllegalArgumentException("Invalid sample buffer capacity=" + capacity);
        }
        this.height = new float[capacity];
        this.ocean = new boolean[capacity];
        this.rainfall = new float[capacity];
        this.pondDensity = new float[capacity];
        this.wetness = new float[capacity];
        this.climateZoned = new boolean[capacity];
        this.permission = new byte[capacity];
        this.fluidProfile = new String[capacity];
    }

    public float[] height() {
        return height;
    }

    public boolean[] ocean() {
        return ocean;
    }

    public float[] rainfall() {
        return rainfall;
    }

    public float[] pondDensity() {
        return pondDensity;
    }

    public float[] wetness() {
        return wetness;
    }

    public boolean[] climateZoned() {
        return climateZoned;
    }

    public byte[] permission() {
        return permission;
    }

    public String[] fluidProfile() {
        return fluidProfile;
    }

    public boolean closed(int index) {
        return (permission[index] & CLOSED) != 0;
    }

    /** Leaves a point its height and takes all water from it. */
    public void close(int index) {
        ocean[index] = false;
        rainfall[index] = 0f;
        pondDensity[index] = 0f;
        permission[index] = CLOSED;
    }

    public void copyTo(HydrologySampleBuffer out, int from, int to) {
        out.height[to] = height[from];
        out.ocean[to] = ocean[from];
        out.rainfall[to] = rainfall[from];
        out.pondDensity[to] = pondDensity[from];
        out.wetness[to] = wetness[from];
        out.climateZoned[to] = climateZoned[from];
        out.permission[to] = permission[from];
        out.fluidProfile[to] = fluidProfile[from];
    }
}
