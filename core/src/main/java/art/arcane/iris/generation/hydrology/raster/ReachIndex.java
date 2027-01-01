package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ReachIndex {
    private static final int BUCKET = 16;
    private static final int CHUNK = 16;

    private final List<Reach> reaches;
    private final List<Pond> ponds;
    private final float[][] corridors;
    private final int[][] footprints;
    private final int originX;
    private final int originZ;
    private final int width;
    private final int depth;
    private final Buckets reachBuckets;
    private final Buckets pondBuckets;
    private final Map<Long, List<Reach>> feeders;
    private final Map<Long, Reach> byId;
    private final Map<Long, List<Pond>> outlets;
    private final List<Reach> leaving;
    private final List<Pond> spilling;

    private ReachIndex(WindowKey window, List<Reach> reaches, List<Pond> ponds) {
        this.reaches = List.copyOf(reaches);
        this.ponds = List.copyOf(ponds);
        this.corridors = new float[this.reaches.size()][];
        for (int index = 0; index < corridors.length; index++) {
            corridors[index] = corridor(this.reaches.get(index));
        }
        this.footprints = new int[this.ponds.size()][];
        for (int index = 0; index < footprints.length; index++) {
            footprints[index] = footprint(this.ponds.get(index).mask());
        }
        int[] bounds = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int index = 0; index < corridors.length; index++) {
            visitReach(index, (item, minX, minZ, maxX, maxZ) -> include(bounds, minX, minZ, maxX, maxZ));
        }
        for (int index = 0; index < footprints.length; index++) {
            visitPond(index, (item, minX, minZ, maxX, maxZ) -> include(bounds, minX, minZ, maxX, maxZ));
        }
        boolean empty = bounds[0] > bounds[2];
        this.originX = empty ? 0 : bounds[0];
        this.originZ = empty ? 0 : bounds[1];
        this.width = empty ? 0 : Math.addExact(Math.subtractExact(bounds[2], bounds[0]), 1);
        this.depth = empty ? 0 : Math.addExact(Math.subtractExact(bounds[3], bounds[1]), 1);
        int[] last = new int[Math.multiplyExact(width, depth)];
        this.reachBuckets = buckets(corridors.length, this::visitReach, last);
        this.pondBuckets = buckets(footprints.length, this::visitPond, last);
        this.feeders = feeders(this.reaches);
        this.byId = byId(window, this.reaches);
        this.outlets = outlets(this.ponds);
        this.leaving = this.reaches.stream().filter(reach -> reach.downstreamId() != 0L && !byId.containsKey(reach.downstreamId())).toList();
        this.spilling = this.ponds.stream().filter(pond -> pond.outletReachId() != 0L && !byId.containsKey(pond.outletReachId())).toList();
    }

    public static ReachIndex build(WindowKey window, List<Reach> reaches, List<Pond> ponds) {
        return new ReachIndex(Objects.requireNonNull(window, "window"), reaches, ponds);
    }

    public void candidates(int chunkX, int chunkZ, int halo, List<Reach> outReaches, List<Pond> outPonds) {
        if (halo < 0) {
            throw new IllegalArgumentException("Negative candidate halo " + halo);
        }
        int minBlockX = Math.subtractExact(Math.multiplyExact(chunkX, CHUNK), halo);
        int minBlockZ = Math.subtractExact(Math.multiplyExact(chunkZ, CHUNK), halo);
        int endBlockX = Math.addExact(minBlockX, CHUNK + 2 * halo);
        int endBlockZ = Math.addExact(minBlockZ, CHUNK + 2 * halo);
        float minX = chunkX * 16f - halo;
        float maxX = chunkX * 16f + 16f + halo;
        float minZ = chunkZ * 16f - halo;
        float maxZ = chunkZ * 16f + 16f + halo;
        reachesIn(minX, minZ, maxX, maxZ, outReaches);
        BitSet wet = gather(pondBuckets, minBlockX, minBlockZ, endBlockX - 1, endBlockZ - 1, ponds.size());
        for (int index = wet.nextSetBit(0); index >= 0; index = wet.nextSetBit(index + 1)) {
            int[] footprint = footprints[index];
            if (footprint[0] < endBlockX && footprint[2] > minBlockX && footprint[1] < endBlockZ && footprint[3] > minBlockZ) {
                outPonds.add(ponds.get(index));
            }
        }
    }

    /** Adds every reach whose water or banks may touch the area. */
    void reachesIn(float minX, float minZ, float maxX, float maxZ, List<Reach> out) {
        BitSet found = gather(reachBuckets, (int) Math.floor(minX), (int) Math.floor(minZ), (int) Math.ceil(maxX), (int) Math.ceil(maxZ), reaches.size());
        for (int index = found.nextSetBit(0); index >= 0; index = found.nextSetBit(index + 1)) {
            if (meets(corridors[index], minX, minZ, maxX, maxZ)) {
                out.add(reaches.get(index));
            }
        }
    }

    /**
     * Bytes this index adds on top of the reaches and ponds it shares with its window plan.
     */
    public long retainedBytes() {
        long bytes = HeapBytes.object(HeapBytes.references(11L) + 4L * Integer.BYTES) + HeapBytes.of(corridors) + HeapBytes.of(footprints);
        for (float[] corridor : corridors) {
            bytes += HeapBytes.of(corridor);
        }
        for (int[] footprint : footprints) {
            bytes += HeapBytes.of(footprint);
        }
        bytes += reachBuckets.retainedBytes() + pondBuckets.retainedBytes();
        bytes += mapBytes(feeders.size()) + mapBytes(byId.size()) + mapBytes(outlets.size());
        bytes += HeapBytes.list(leaving.size()) + HeapBytes.list(spilling.size());
        for (List<Reach> fed : feeders.values()) {
            bytes += HeapBytes.list(fed.size());
        }
        for (List<Pond> drained : outlets.values()) {
            bytes += HeapBytes.list(drained.size());
        }
        return bytes;
    }

    private static long mapBytes(int entries) {
        return HeapBytes.object(HeapBytes.REFERENCE + Integer.BYTES) + HeapBytes.array(4L * entries, HeapBytes.REFERENCE)
                + entries * HeapBytes.BOXED_LONG;
    }

    public List<Reach> feeders(long downstreamId) {
        return feeders.getOrDefault(downstreamId, List.of());
    }

    /** The reaches that run into a stretch another window has to plan. */
    public List<Reach> leaving() {
        return leaving;
    }

    /** The ponds whose outlet another window has to plan. */
    public List<Pond> spilling() {
        return spilling;
    }

    public Reach reach(long id) {
        return byId.get(id);
    }

    public List<Pond> outletPonds(long outletReachId) {
        return outlets.getOrDefault(outletReachId, List.of());
    }

    public static ReachHit nearest(List<Reach> candidates, double x, double z) {
        int segments = 0;
        for (Reach reach : candidates) {
            segments += reach.xs().length - 1;
        }
        ReachSegments table = new ReachSegments(segments);
        for (Reach reach : candidates) {
            table.addAll(reach);
        }
        ReachCursor cursor = new ReachCursor();
        table.nearest(x, z, ReachSegments.Scope.NEAREST, cursor);
        return cursor.hit();
    }

    private static Map<Long, List<Reach>> feeders(List<Reach> reaches) {
        Map<Long, List<Reach>> grouped = new HashMap<>();
        for (Reach reach : reaches) {
            grouped.computeIfAbsent(reach.downstreamId(), ignored -> new ArrayList<>()).add(reach);
        }
        Map<Long, List<Reach>> frozen = new HashMap<>();
        for (Map.Entry<Long, List<Reach>> entry : grouped.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(frozen);
    }

    private static Map<Long, Reach> byId(WindowKey window, List<Reach> reaches) {
        Map<Long, Reach> byId = new HashMap<>();
        for (Reach reach : reaches) {
            if (byId.putIfAbsent(reach.id(), reach) != null) {
                throw new IllegalStateException("Reach id " + reach.id() + " appears twice in the plan of window " + window);
            }
        }
        return Map.copyOf(byId);
    }

    private static Map<Long, List<Pond>> outlets(List<Pond> ponds) {
        Map<Long, List<Pond>> grouped = new HashMap<>();
        for (Pond pond : ponds) {
            if (pond.outletReachId() != 0L) {
                grouped.computeIfAbsent(pond.outletReachId(), ignored -> new ArrayList<>()).add(pond);
            }
        }
        Map<Long, List<Pond>> frozen = new HashMap<>();
        for (Map.Entry<Long, List<Pond>> entry : grouped.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(frozen);
    }

    private static float[] corridor(Reach reach) {
        int segments = reach.xs().length - 1;
        float[] boxes = new float[segments * 4];
        for (int segment = 0; segment < segments; segment++) {
            float x0 = reach.xs()[segment];
            float x1 = reach.xs()[segment + 1];
            float z0 = reach.zs()[segment];
            float z1 = reach.zs()[segment + 1];
            float widest = Math.max(reach.halfWidth()[segment], reach.halfWidth()[segment + 1]);
            float radius = widest + reach.tier().bankReach(widest);
            boxes[segment * 4] = Math.min(x0, x1) - radius;
            boxes[segment * 4 + 1] = Math.min(z0, z1) - radius;
            boxes[segment * 4 + 2] = Math.max(x0, x1) + radius;
            boxes[segment * 4 + 3] = Math.max(z0, z1) + radius;
        }
        return boxes;
    }

    private static int[] footprint(PondMask mask) {
        int half = mask.step() >> 1;
        int minX = mask.originX() - half;
        int minZ = mask.originZ() - half;
        return new int[]{minX, minZ, minX + mask.width() * mask.step(), minZ + mask.depth() * mask.step()};
    }

    private static boolean meets(float[] boxes, float minX, float minZ, float maxX, float maxZ) {
        for (int box = 0; box < boxes.length; box += 4) {
            if (boxes[box] <= maxX && boxes[box + 2] >= minX && boxes[box + 1] <= maxZ && boxes[box + 3] >= minZ) {
                return true;
            }
        }
        return false;
    }

    private void visitReach(int index, Area area) {
        float[] boxes = corridors[index];
        int left = 0;
        int top = 0;
        int right = 0;
        int bottom = 0;
        for (int box = 0; box < boxes.length; box += 4) {
            int minX = bucket(boxes[box]);
            int minZ = bucket(boxes[box + 1]);
            int maxX = bucket(boxes[box + 2]);
            int maxZ = bucket(boxes[box + 3]);
            // Short adjacent segments often occupy exactly the same buckets.
            if (box == 0 || minX < left || minZ < top || maxX > right || maxZ > bottom) {
                area.accept(index, minX, minZ, maxX, maxZ);
                left = minX;
                top = minZ;
                right = maxX;
                bottom = maxZ;
            }
        }
    }

    private void visitPond(int index, Area area) {
        int[] footprint = footprints[index];
        if (footprint[2] > footprint[0] && footprint[3] > footprint[1]) {
            area.accept(index, bucket(footprint[0]), bucket(footprint[1]), bucket(footprint[2] - 1), bucket(footprint[3] - 1));
        }
    }

    private static int bucket(float block) {
        return (int) Math.floor(block / BUCKET);
    }

    private static int bucket(int block) {
        return Math.floorDiv(block, BUCKET);
    }

    private static void include(int[] bounds, int minX, int minZ, int maxX, int maxZ) {
        bounds[0] = Math.min(bounds[0], minX);
        bounds[1] = Math.min(bounds[1], minZ);
        bounds[2] = Math.max(bounds[2], maxX);
        bounds[3] = Math.max(bounds[3], maxZ);
    }

    private Buckets buckets(int items, Visitor visitor, int[] last) {
        if (items == 0) {
            return new Buckets(new int[1], new int[0]);
        }
        int cells = last.length;
        int[] counts = new int[cells + 1];
        Arrays.fill(last, -1);
        for (int item = 0; item < items; item++) {
            visitor.visit(item, (index, minX, minZ, maxX, maxZ) -> {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        int cell = (z - originZ) * width + (x - originX);
                        if (last[cell] != index) {
                            last[cell] = index;
                            counts[cell + 1]++;
                        }
                    }
                }
            });
        }
        for (int cell = 0; cell < cells; cell++) {
            counts[cell + 1] = Math.addExact(counts[cell + 1], counts[cell]);
        }
        int[] entries = new int[counts[cells]];
        // Advance each bucket's start as we write it, saving a second grid of write positions.
        Arrays.fill(last, -1);
        for (int item = 0; item < items; item++) {
            visitor.visit(item, (index, minX, minZ, maxX, maxZ) -> {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        int cell = (z - originZ) * width + (x - originX);
                        if (last[cell] != index) {
                            last[cell] = index;
                            entries[counts[cell]++] = index;
                        }
                    }
                }
            });
        }
        // Each position now holds its bucket's end, which starts the next bucket.
        System.arraycopy(counts, 0, counts, 1, cells);
        counts[0] = 0;
        return new Buckets(counts, entries);
    }

    private BitSet gather(Buckets buckets, int minBlockX, int minBlockZ, int maxBlockX, int maxBlockZ, int size) {
        BitSet found = new BitSet(size);
        if (buckets.entries().length == 0) {
            return found;
        }
        int minX = Math.max(bucket(minBlockX) - originX, 0);
        int minZ = Math.max(bucket(minBlockZ) - originZ, 0);
        int maxX = Math.min(bucket(maxBlockX) - originX, width - 1);
        int maxZ = Math.min(bucket(maxBlockZ) - originZ, depth - 1);
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                int cell = z * width + x;
                for (int entry = buckets.offsets()[cell]; entry < buckets.offsets()[cell + 1]; entry++) {
                    found.set(buckets.entries()[entry]);
                }
            }
        }
        return found;
    }

    private interface Area {
        void accept(int item, int minX, int minZ, int maxX, int maxZ);
    }

    private interface Visitor {
        void visit(int item, Area area);
    }

    private record Buckets(int[] offsets, int[] entries) {
        private long retainedBytes() {
            return HeapBytes.object(HeapBytes.references(2L)) + HeapBytes.of(offsets) + HeapBytes.of(entries);
        }

    }
}
