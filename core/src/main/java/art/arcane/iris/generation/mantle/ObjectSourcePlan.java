package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterMarker;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ObjectSourcePlan {
    static final ObjectSourcePlan EMPTY = new ObjectSourcePlan(List.of());
    private static final int PLAN_BYTES = 160;
    private static final int DESTINATION_BYTES = 12;
    private static final int MUTATION_BYTES = 8;
    private static final int VALUE_BYTES = 8;
    private static final int PLACEMENT_BYTES = 128;
    private static final int PLACEMENT_DESTINATION_BYTES = 40;
    private static final int UNKNOWN_PAYLOAD_BYTES = 256;
    private static final int CUSTOM_BIT = 1 << 8;
    private static final int CANOPY_BIT = 1 << 9;
    private static final int ENTERS_WATER_BIT = 1 << 10;
    private static final int FORCED_BIT = 1 << 11;
    private static final int Y_SHIFT = 12;
    private static final int MAXIMUM_Y = (1 << (31 - Y_SHIFT)) - 1;

    private final long[] destinations;
    private final int[] offsets;
    private final int[] cells;
    private final int[] valueIndexes;
    private final Object[] values;
    private final Placement[] placements;
    private final int estimatedRetainedBytes;

    ObjectSourcePlan(List<ObjectDestinationTransaction.Mutation> mutations) {
        this(MutationLog.of(mutations), 0, List.of());
    }

    ObjectSourcePlan(List<ObjectDestinationTransaction.Mutation> mutations, List<ObjectDestinationTransaction.PlacementRange> accepted) {
        this(MutationLog.of(mutations), 0, accepted);
    }

    ObjectSourcePlan(MutationLog log, int from, List<ObjectDestinationTransaction.PlacementRange> accepted) {
        int count = log.size() - from;
        Long2IntOpenHashMap destinationSlots = new Long2IntOpenHashMap();
        destinationSlots.defaultReturnValue(-1);
        LongArrayList firstSeen = new LongArrayList();
        for (int index = 0; index < count; index++) {
            long destination = destinationKey(log, from + index);
            if (destinationSlots.putIfAbsent(destination, firstSeen.size()) == -1) {
                firstSeen.add(destination);
            }
        }
        destinations = firstSeen.toLongArray();
        Arrays.sort(destinations);
        for (int slot = 0; slot < destinations.length; slot++) {
            destinationSlots.put(destinations[slot], slot);
        }
        offsets = new int[destinations.length + 1];
        for (int index = 0; index < count; index++) {
            offsets[destinationSlots.get(destinationKey(log, from + index)) + 1]++;
        }
        for (int slot = 0; slot < destinations.length; slot++) {
            offsets[slot + 1] += offsets[slot];
        }
        int[] cursor = Arrays.copyOf(offsets, destinations.length);
        int[] positions = new int[count];
        cells = new int[count];
        valueIndexes = new int[count];
        ValueTable table = new ValueTable();
        for (int index = 0; index < count; index++) {
            int logged = from + index;
            int position = cursor[destinationSlots.get(destinationKey(log, logged))]++;
            positions[index] = position;
            int y = log.y(logged);
            if (y < 0 || y > MAXIMUM_Y) {
                throw new IllegalArgumentException("Object mutation height is outside the plan range: " + y);
            }
            cells[position] = (y << Y_SHIFT) | (log.custom(logged) ? CUSTOM_BIT : 0) | (log.canopy(logged) ? CANOPY_BIT : 0)
                    | waterBits(log.waterRule(logged)) | ((log.z(logged) & 15) << 4) | (log.x(logged) & 15);
            valueIndexes[position] = table.indexOf(log.value(logged));
        }
        values = table.values.toArray();

        ArrayList<Placement> crossing = new ArrayList<>();
        for (int ordinal = 0; ordinal < accepted.size(); ordinal++) {
            ObjectDestinationTransaction.PlacementRange range = accepted.get(ordinal);
            Placement placement = crossingPlacement(ordinal, range.start(), range.end(), log, from, destinationSlots, positions);
            if (placement != null) {
                crossing.add(placement);
            }
        }
        placements = crossing.toArray(new Placement[0]);

        long weight = PLAN_BYTES
                + (long) destinations.length * DESTINATION_BYTES
                + (long) count * MUTATION_BYTES
                + table.payloadBytes
                + (long) values.length * VALUE_BYTES;
        for (Placement placement : placements) {
            weight += PLACEMENT_BYTES + (long) placement.touched().size() * PLACEMENT_DESTINATION_BYTES;
        }
        estimatedRetainedBytes = (int) Math.min(Integer.MAX_VALUE, weight);
    }

    private ObjectSourcePlan(long[] destinations) {
        this.destinations = destinations;
        this.offsets = new int[destinations.length + 1];
        this.cells = new int[0];
        this.valueIndexes = new int[0];
        this.values = new Object[0];
        this.placements = new Placement[0];
        this.estimatedRetainedBytes = PLAN_BYTES + destinations.length * DESTINATION_BYTES;
    }

    ObjectSourcePlan destinationIndex() {
        return new ObjectSourcePlan(destinations);
    }

    private static Placement crossingPlacement(
            int ordinal,
            int start,
            int end,
            MutationLog log,
            int from,
            Long2IntOpenHashMap destinationSlots,
            int[] positions
    ) {
        if (start < 0 || end > log.size() - from || start >= end) {
            throw new IllegalArgumentException("Object placement range is outside the plan");
        }
        long first = destinationKey(log, from + start);
        int index = start + 1;
        while (index < end && destinationKey(log, from + index) == first) {
            index++;
        }
        if (index == end) {
            return null;
        }
        LongArrayList touched = new LongArrayList(4);
        Long2IntOpenHashMap touchedIndexes = new Long2IntOpenHashMap(4);
        touchedIndexes.defaultReturnValue(-1);
        ArrayList<int[]> runs = new ArrayList<>(4);
        int minimumX = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;
        for (int mutationIndex = start; mutationIndex < end; mutationIndex++) {
            int mutationX = log.x(from + mutationIndex);
            int mutationZ = log.z(from + mutationIndex);
            minimumX = Math.min(minimumX, mutationX);
            minimumZ = Math.min(minimumZ, mutationZ);
            maximumX = Math.max(maximumX, mutationX);
            maximumZ = Math.max(maximumZ, mutationZ);
            long destination = destinationKey(mutationX >> 4, mutationZ >> 4);
            int touchedIndex = touchedIndexes.get(destination);
            if (touchedIndex < 0) {
                touchedIndexes.put(destination, touched.size());
                touched.add(destination);
                runs.add(new int[]{destinationSlots.get(destination), positions[mutationIndex], 1});
            } else {
                runs.get(touchedIndex)[2]++;
            }
        }
        int size = touched.size();
        ArrayList<ObjectContinuationBundle.ChunkPosition> chunks = new ArrayList<>(size);
        int[] slots = new int[size];
        int[] runStarts = new int[size];
        int[] runLengths = new int[size];
        for (int touchedIndex = 0; touchedIndex < size; touchedIndex++) {
            long destination = touched.getLong(touchedIndex);
            chunks.add(new ObjectContinuationBundle.ChunkPosition(destinationX(destination), destinationZ(destination)));
            int[] run = runs.get(touchedIndex);
            slots[touchedIndex] = run[0];
            runStarts[touchedIndex] = run[1];
            runLengths[touchedIndex] = run[2];
        }
        return new Placement(ordinal, new ObjectContinuationBundle.Bounds(minimumX, minimumZ, maximumX, maximumZ),
                List.copyOf(chunks), slots, runStarts, runLengths);
    }

    int destinationSlot(int chunkX, int chunkZ) {
        return Arrays.binarySearch(destinations, destinationKey(chunkX, chunkZ));
    }

    int destinationCount() {
        return destinations.length;
    }

    boolean isEmpty() {
        return destinations.length == 0;
    }

    int slotStart(int slot) {
        return offsets[slot];
    }

    int slotEnd(int slot) {
        return offsets[slot + 1];
    }

    int cellAt(int index) {
        return cells[index];
    }

    Object valueAt(int index) {
        return values[valueIndexes[index]];
    }

    static int cellX(int cell) {
        return cell & 15;
    }

    static int cellZ(int cell) {
        return (cell >>> 4) & 15;
    }

    static int cellY(int cell) {
        return cell >>> Y_SHIFT;
    }

    static boolean isCustom(int cell) {
        return (cell & CUSTOM_BIT) != 0;
    }

    static boolean isCanopy(int cell) {
        return (cell & CANOPY_BIT) != 0;
    }

    static ObjectWaterRule waterRule(int cell) {
        if ((cell & FORCED_BIT) != 0) {
            return ObjectWaterRule.FORCED;
        }
        return (cell & ENTERS_WATER_BIT) != 0 ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT;
    }

    private static int waterBits(ObjectWaterRule rule) {
        return switch (rule) {
            case KEEP_OUT -> 0;
            case ENTERS_WATER -> ENTERS_WATER_BIT;
            case FORCED -> FORCED_BIT;
        };
    }

    ObjectDestinationTransaction.Mutation mutationAt(int chunkX, int chunkZ, int index) {
        int cell = cells[index];
        int x = (chunkX << 4) | cellX(cell);
        int z = (chunkZ << 4) | cellZ(cell);
        int y = cellY(cell);
        Object value = valueAt(index);
        return isCustom(cell)
                ? new ObjectDestinationTransaction.CustomBlockMutation(
                new ObjectDestinationTransaction.DataKey(x, y, z, NativeBlockState.class), (NativeBlockState) value, isCanopy(cell))
                : new ObjectDestinationTransaction.SetMutation(
                new ObjectDestinationTransaction.DataKey(x, y, z, typeOf(value)), value, isCanopy(cell));
    }

    List<ObjectDestinationTransaction.Mutation> mutationsFor(int chunkX, int chunkZ) {
        int slot = destinationSlot(chunkX, chunkZ);
        return slot < 0 ? List.of() : decode(chunkX, chunkZ, offsets[slot], offsets[slot + 1] - offsets[slot]);
    }

    void persistContinuations(MantleWriter writer, ObjectContinuationBundle.Kind kind, int sourceX, int sourceZ, int destinationX, int destinationZ) {
        if (placements.length == 0) {
            return;
        }
        int destinationSlot = destinationSlot(destinationX, destinationZ);
        if (destinationSlot < 0) {
            return;
        }
        for (Placement placement : placements) {
            if (!placement.touches(destinationSlot)) {
                continue;
            }
            ObjectContinuationBundle.PlacementKey key = new ObjectContinuationBundle.PlacementKey(kind, sourceX, sourceZ, placement.ordinal());
            for (int touchedIndex = 0; touchedIndex < placement.slots().length; touchedIndex++) {
                if (placement.slots()[touchedIndex] == destinationSlot) {
                    continue;
                }
                ObjectContinuationBundle.ChunkPosition target = placement.touched().get(touchedIndex);
                int runStart = placement.runStarts()[touchedIndex];
                int runLength = placement.runLengths()[touchedIndex];
                writer.withChunkFence(target.x(), target.z(), () -> {
                    MantleChunk<Matter> chunk = writer.acquireChunk(target.x(), target.z());
                    if (chunk.isFlagged(MantleFlag.REAL)) {
                        return;
                    }
                    int x = target.x() << 4;
                    int z = target.z() << 4;
                    ObjectContinuationBundle bundle = writer.getDataIfPresent(x, 0, z, ObjectContinuationBundle.class);
                    if (bundle != null) {
                        for (ObjectContinuationBundle.Fragment existing : bundle.fragments()) {
                            if (existing.key().equals(key)) {
                                return;
                            }
                        }
                    }
                    ObjectContinuationBundle.Fragment fragment = new ObjectContinuationBundle.Fragment(key, placement.bounds(), placement.touched(),
                            encode(runStart, runLength, writer.getMantle().getWorldHeight()));
                    writer.setData(x, 0, z, bundle == null ? new ObjectContinuationBundle(List.of(fragment)) : bundle.with(fragment));
                });
            }
        }
    }

    private List<ObjectDestinationTransaction.Mutation> decode(int chunkX, int chunkZ, int start, int length) {
        List<ObjectDestinationTransaction.Mutation> decoded = new ArrayList<>(length);
        for (int index = start; index < start + length; index++) {
            decoded.add(mutationAt(chunkX, chunkZ, index));
        }
        return List.copyOf(decoded);
    }

    /** @param mutations all in one chunk */
    static byte[] encode(List<ObjectDestinationTransaction.Mutation> mutations, int height) {
        return new ObjectSourcePlan(mutations).encode(0, mutations.size(), height);
    }

    private byte[] encode(int start, int length, int height) {
        IrisMatterSupport.ensureRegistered();
        Matter payload = new IrisMatter(16, height, 16);
        boolean skipCanopy = false;
        for (int index = start; index < start + length; index++) {
            int cell = cells[index];
            int x = cellX(cell);
            int y = cellY(cell);
            int z = cellZ(cell);
            Object value = valueAt(index);
            boolean canopy = isCanopy(cell);
            if (value instanceof NativeBlockState) {
                skipCanopy = !ObjectContinuationPersistence.beginBlock(payload, x, y, z, canopy);
            }
            if (canopy && skipCanopy) {
                continue;
            }
            if (isCustom(cell)) {
                NativeBlockState state = (NativeBlockState) value;
                MantleWriter.sliceOf(payload, NativeBlockState.class).set(x, y, z, state.placementBaseState());
                MantleWriter.sliceOf(payload, Identifier.class).set(x, y, z, Identifier.fromString(state.deferredPlacementKey()));
                continue;
            }
            if (value instanceof NativeBlockState) {
                MantleWriter.sliceOf(payload, Identifier.class).set(x, y, z, null);
            }
            MantleWriter.sliceOf(payload, typeOf(value)).set(x, y, z, value);
        }
        return ObjectContinuationBundle.encode(payload);
    }

    int estimatedRetainedBytes() {
        return estimatedRetainedBytes;
    }

    static Class<?> typeOf(Object value) {
        return value instanceof NativeBlockState ? NativeBlockState.class : value.getClass();
    }

    private static long destinationKey(MutationLog log, int index) {
        return destinationKey(log.x(index) >> 4, log.z(index) >> 4);
    }

    static long destinationKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xffffffffL);
    }

    private static int destinationX(long destination) {
        return (int) (destination >> 32);
    }

    private static int destinationZ(long destination) {
        return (int) destination;
    }

    private static long payloadBytes(Object value) {
        return switch (value) {
            case String text -> stringBytes(text);
            case TreeBlockMaterial material -> 16L + stringBytes(material.materialKey());
            case Identifier identifier -> 24L + stringBytes(identifier.namespace()) + stringBytes(identifier.key());
            case NativeBlockState ignored -> 0L;
            case MatterCavern cavern -> 24L + stringBytes(cavern.getCustomBiome());
            case HydrologyCaveCell cell -> 48L + stringBytes(cell.fluidProfileKey());
            case MatterMarker marker -> 16L + stringBytes(marker.getTag());
            case TileWrapper ignored -> 4L * UNKNOWN_PAYLOAD_BYTES;
            case Enum<?> ignored -> 0L;
            case Number ignored -> 16L;
            case Boolean ignored -> 16L;
            case Character ignored -> 16L;
            default -> UNKNOWN_PAYLOAD_BYTES;
        };
    }

    private static long stringBytes(String value) {
        return value == null ? 0L : 48L + 2L * value.length();
    }

    static final class ValueTable {
        private final ArrayList<Object> values = new ArrayList<>();
        private final Object2IntOpenHashMap<Object> equalValues = new Object2IntOpenHashMap<>();
        private final Reference2IntOpenHashMap<Object> identityValues = new Reference2IntOpenHashMap<>();
        private long payloadBytes;

        ValueTable() {
            equalValues.defaultReturnValue(-1);
            identityValues.defaultReturnValue(-1);
        }

        Object get(int index) {
            return values.get(index);
        }

        int size() {
            return values.size();
        }

        long payloadBytes() {
            return payloadBytes;
        }

        int indexOf(Object value) {
            boolean byValue = value instanceof String || value instanceof TreeBlockMaterial;
            int index = byValue ? equalValues.getInt(value) : identityValues.getInt(value);
            if (index >= 0) {
                return index;
            }
            index = values.size();
            values.add(value);
            payloadBytes += ObjectSourcePlan.payloadBytes(value);
            if (byValue) {
                equalValues.put(value, index);
            } else {
                identityValues.put(value, index);
            }
            return index;
        }
    }

    private record Placement(int ordinal, ObjectContinuationBundle.Bounds bounds,
                             List<ObjectContinuationBundle.ChunkPosition> touched,
                             int[] slots, int[] runStarts, int[] runLengths) {
        private boolean touches(int slot) {
            for (int touchedSlot : slots) {
                if (touchedSlot == slot) {
                    return true;
                }
            }
            return false;
        }
    }
}
