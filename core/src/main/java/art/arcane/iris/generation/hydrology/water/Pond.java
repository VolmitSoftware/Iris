package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.cache.HeapBytes;

public record Pond(
        long id,
        PondKind kind,
        int level,
        int floor,
        int spillX,
        int spillZ,
        float spillHeight,
        PondMask mask,
        long outletReachId,
        int damRaise,
        String fluid,
        int floorX,
        int floorZ
) {
    public long retainedBytes() {
        return HeapBytes.object(HeapBytes.references(3L) + 2L * Long.BYTES + 7L * Integer.BYTES + Float.BYTES) + mask.retainedBytes();
    }

    public Pond withOutletReachId(long outletReachId) {
        return new Pond(id, kind, level, floor, spillX, spillZ, spillHeight, mask, outletReachId, damRaise, fluid, floorX, floorZ);
    }
}
