package art.arcane.iris.probe.cave;

import art.arcane.iris.generation.hydrology.plan.WindowKey;

/** A square of chunks to generate for one target. {@code worldY} is null when any depth will do. */
public record CaveSite(String target, String origin, int chunkX, int chunkZ, Integer worldY) {
    static CaveSite at(String target, String origin, CaveMap.Point point, Integer worldY) {
        return new CaveSite(target, origin, point.x() >> 4, point.z() >> 4, worldY);
    }

    /** The square of rivers and lakes that is planned as one. */
    public WindowKey window() {
        return WindowKey.containing(blockX(), blockZ());
    }

    public int blockX() {
        return (chunkX << 4) + 8;
    }

    public int blockZ() {
        return (chunkZ << 4) + 8;
    }
}
