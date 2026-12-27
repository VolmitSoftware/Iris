package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

public record WindowKey(int wx, int wz) {
    public static final int SIZE = 512;
    private static final int WINDOWS_PER_REGION = RegionKey.SIZE / SIZE;

    public static WindowKey containing(int blockX, int blockZ) {
        return new WindowKey(Math.floorDiv(blockX, SIZE), Math.floorDiv(blockZ, SIZE));
    }

    /** A reach belongs to the window it ends in. */
    public static WindowKey owning(Reach reach) {
        int last = reach.xs().length - 1;
        return containing((int) Math.floor(reach.xs()[last]), (int) Math.floor(reach.zs()[last]));
    }

    public static WindowKey owning(Pond pond) {
        return containing(pond.floorX(), pond.floorZ());
    }

    public RegionKey region() {
        return new RegionKey(Math.floorDiv(wx, WINDOWS_PER_REGION), Math.floorDiv(wz, WINDOWS_PER_REGION));
    }
}
