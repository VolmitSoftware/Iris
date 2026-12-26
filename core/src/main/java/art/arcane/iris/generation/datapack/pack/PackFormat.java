package art.arcane.iris.generation.datapack.pack;

/** The data format number of a pack. */
public record PackFormat(int major, int minor) implements Comparable<PackFormat> {
    /** Minecraft 26.4, the format that everything in this package computes. */
    public static final PackFormat CURRENT = new PackFormat(129, 0);

    public static PackFormat of(int major) {
        return new PackFormat(major, 0);
    }

    public boolean before(PackFormat other) {
        return compareTo(other) < 0;
    }

    @Override
    public int compareTo(PackFormat other) {
        int majors = Integer.compare(major, other.major);
        return majors != 0 ? majors : Integer.compare(minor, other.minor);
    }

    @Override
    public String toString() {
        return minor == Integer.MAX_VALUE ? major + ".*" : major + "." + minor;
    }
}
