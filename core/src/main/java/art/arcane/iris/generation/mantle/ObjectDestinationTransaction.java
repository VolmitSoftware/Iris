package art.arcane.iris.generation.mantle;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.structure.layout.EngineLayoutTerrain;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.jetbrains.annotations.Nullable;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.List;

final class ObjectDestinationTransaction implements ObjectPassPlacer {
    private static final byte CARVED = 1;
    private static final byte CLOSED = 0;
    private static final byte UNTOUCHED = -1;

    private final MantleWriter writer;
    private final int destinationChunkX;
    private final int destinationChunkZ;
    private final int worldHeight;
    private final MutationLog log = new MutationLog();
    private final PlacementOverlay overlay = new PlacementOverlay(log);
    private final List<PlacementRange> placements = new ArrayList<>();
    private final Long2ObjectOpenHashMap<List<StructureWork>> structures = new Long2ObjectOpenHashMap<>(4);
    private LayoutTerrain structureTerrain;
    private BlockPosition canopyPosition;
    private boolean subterrainKnown;
    private int subterrainX;
    private int subterrainY;
    private int subterrainZ;
    private boolean subterrainProtects;
    private ObjectHydrologyVeto waterVeto;
    private ObjectWaterRule waterRule = ObjectWaterRule.KEEP_OUT;

    ObjectDestinationTransaction(MantleWriter writer, int destinationChunkX, int destinationChunkZ) {
        this.writer = writer;
        this.destinationChunkX = destinationChunkX;
        this.destinationChunkZ = destinationChunkZ;
        this.worldHeight = writer.getMantle().getWorldHeight();
    }

    void commit() {
        writer.withChunkFence(destinationChunkX, destinationChunkZ, this::commitFenced);
    }

    int mutationCheckpoint() {
        return log.size();
    }

    ObjectSourcePlan sourcePlanSince(int checkpoint) {
        if (checkpoint < 0 || checkpoint > log.size()) {
            throw new IllegalArgumentException("Mutation checkpoint is outside the transaction");
        }
        ArrayList<PlacementRange> accepted = new ArrayList<>();
        for (PlacementRange placement : placements) {
            if (placement.start() >= checkpoint) {
                accepted.add(new PlacementRange(placement.start() - checkpoint, placement.end() - checkpoint));
            }
        }
        return new ObjectSourcePlan(log, checkpoint, accepted);
    }

    @Override
    public int beginObjectPlacement(ObjectWaterRule rule) {
        waterRule = rule;
        return log.size();
    }

    @Override
    public void recordObjectPlacement(int checkpoint) {
        if (checkpoint < 0 || checkpoint >= log.size()) {
            return;
        }
        if (isInTheWay(checkpoint)) {
            overlay.rollBack(checkpoint);
        } else {
            placements.add(new PlacementRange(checkpoint, log.size()));
        }
    }

    /** A structure clears an object away as a whole, and so it does with a tree that one of its buildings meets. */
    private boolean isInTheWay(int checkpoint) {
        boolean met = false;
        int chunkX = 0;
        int chunkZ = 0;
        List<StructureWork> here = null;
        for (int index = checkpoint; index < log.size(); index++) {
            if (!(log.value(index) instanceof String)) {
                continue;
            }
            int x = log.x(index);
            int y = log.y(index);
            int z = log.z(index);
            if (here == null || x >> 4 != chunkX || z >> 4 != chunkZ) {
                chunkX = x >> 4;
                chunkZ = z >> 4;
                here = structures(chunkX, chunkZ);
            }
            for (StructureWork structure : here) {
                if (structure.clears(structureTerrain, x, y, z)) {
                    return true;
                }
                met |= structure.meets(x, y, z);
            }
        }
        return met && isTree(checkpoint);
    }

    private List<StructureWork> structures(int chunkX, int chunkZ) {
        long chunk = columnKey(chunkX, chunkZ);
        List<StructureWork> known = structures.get(chunk);
        if (known == null) {
            known = writer.structures(chunkX, chunkZ);
            structures.put(chunk, known);
            if (structureTerrain == null && !known.isEmpty()) {
                structureTerrain = new EngineLayoutTerrain(getEngine());
            }
        }
        return known;
    }

    /** Whether any of its own blocks is a log, a leaf or a part of a giant mushroom or cactus. */
    private boolean isTree(int checkpoint) {
        for (int index = checkpoint; index < log.size(); index++) {
            if (!(log.value(index) instanceof String)) {
                continue;
            }
            NativeBlockState state = overlay.find(overlay.last(log.x(index), log.y(index), log.z(index)), NativeBlockState.class);
            if (state != null && B.isSolidPlant(state)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void endObjectPlacement() {
        waterRule = ObjectWaterRule.KEEP_OUT;
    }

    void apply(ObjectSourcePlan plan) {
        int slot = plan.destinationSlot(destinationChunkX, destinationChunkZ);
        if (slot < 0) {
            return;
        }
        int baseX = destinationChunkX << 4;
        int baseZ = destinationChunkZ << 4;
        boolean skipCanopy = false;
        int end = plan.slotEnd(slot);
        for (int index = plan.slotStart(slot); index < end; index++) {
            int cell = plan.cellAt(index);
            int x = baseX | ObjectSourcePlan.cellX(cell);
            int y = ObjectSourcePlan.cellY(cell);
            int z = baseZ | ObjectSourcePlan.cellZ(cell);
            Object value = plan.valueAt(index);
            boolean custom = ObjectSourcePlan.isCustom(cell);
            boolean canopy = ObjectSourcePlan.isCanopy(cell);
            ObjectWaterRule rule = ObjectSourcePlan.waterRule(cell);
            if (custom || value instanceof NativeBlockState) {
                NativeBlockState existing = canopy ? get(x, y, z) : null;
                skipCanopy = existing != null && existing.isSolid();
            }
            if (canopy && skipCanopy) {
                continue;
            }
            if (custom) {
                set(x, y, z, (NativeBlockState) value, canopy, rule);
            } else {
                setData(x, y, z, value, canopy, rule);
            }
        }
    }

    private void commitFenced() {
        if (log.size() == 0) {
            return;
        }
        PlacementJournal journal = new PlacementJournal(writer, log, overlay);
        try {
            for (int index = 0; index < log.size(); index++) {
                int x = log.x(index);
                int z = log.z(index);
                if (!isDestination(x, z)) {
                    continue;
                }
                journal.capture(index);
                if (log.custom(index)) {
                    writer.set(x, log.y(index), z, (NativeBlockState) log.value(index));
                } else {
                    writer.setData(x, log.y(index), z, log.value(index));
                }
            }
        } catch (Throwable failure) {
            journal.rollBack(failure);
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Object destination publication failed", failure);
        }
    }

    @Override
    public int getHighest(int x, int z, IrisData data) {
        return writer.getHighest(x, z, data);
    }

    @Override
    public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        return writer.getHighest(x, z, data, ignoreFluid);
    }

    @Override
    public void set(int x, int y, int z, NativeBlockState state) {
        set(x, y, z, state, isCanopy(x, y, z), waterRule);
    }

    private void set(int x, int y, int z, NativeBlockState state, boolean canopy, ObjectWaterRule rule) {
        if (state == null) {
            return;
        }
        String placementKey = state.deferredPlacementKey();
        NativeBlockState baseState = state.placementBaseState();
        boolean custom = state.isCustom() && placementKey != null && baseState != null;
        if (custom) {
            if (!canSetBlock(x, y, z) || hydrologyKeeps(x, y, z, baseState.isSolid(), rule)) {
                return;
            }
            overlay.add(x, y, z, state, true, canopy, rule);
            return;
        }
        setData(x, y, z, state, canopy, rule);
    }

    @Override
    public boolean beginTreeCanopy(BlockPosition position) {
        if (!ObjectPassPlacer.super.beginTreeCanopy(position)) {
            return false;
        }
        canopyPosition = position;
        return true;
    }

    @Override
    public void endTreeCanopy() {
        canopyPosition = null;
    }

    private boolean isCanopy(int x, int y, int z) {
        return canopyPosition != null && canopyPosition.getX() == x && canopyPosition.getY() == y && canopyPosition.getZ() == z;
    }

    @Override
    public NativeBlockState waterlogged(int x, int y, int z, NativeBlockState state) {
        return state;
    }

    @Override
    public NativeBlockState getTerrain(int x, int y, int z) {
        return writer.getTerrain(x, y, z);
    }

    @Override
    public NativeBlockState get(int x, int y, int z) {
        NativeBlockState written = overlay.find(overlay.last(x, y, z), NativeBlockState.class);
        return written == null ? writer.getPrerequisiteBlock(x, y, z) : written;
    }

    @Override
    public boolean isPreventingDecay() {
        return writer.isPreventingDecay();
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        byte carving = carving(overlay.last(x, y, z));
        return carving == UNTOUCHED ? writer.isPrerequisiteCarved(x, y, z) : carving == CARVED;
    }

    /** Whether the mutations up to this one open their position, {@link #UNTOUCHED} when they leave that alone. */
    private byte carving(int last) {
        if (last == PlacementOverlay.NONE) {
            return UNTOUCHED;
        }
        NativeBlockState block = overlay.find(last, NativeBlockState.class);
        if (block != null && !block.isAir() && !block.isFluid()) {
            return CLOSED;
        }
        HydrologyCaveCell hydrology = overlay.find(last, HydrologyCaveCell.class);
        if (hydrology != null) {
            return hydrology.carves() ? CARVED : CLOSED;
        }
        return overlay.deciding(last, MatterCavern.class) == PlacementOverlay.NONE ? UNTOUCHED : CARVED;
    }

    @Override
    public boolean isSurfaceSolid(int x, int y, int z) {
        return writer.isSurfaceSolid(x, y, z);
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return B.isSolid(get(x, y, z));
    }

    @Override
    public boolean isUnderwater(int x, int z) {
        return writer.isUnderwater(x, z);
    }

    @Override
    public int getFluidHeight() {
        return writer.getFluidHeight();
    }

    @Override
    public boolean isDebugSmartBore() {
        return writer.isDebugSmartBore();
    }

    @Override
    public void setTile(int x, int y, int z, TileData tile) {
        if (tile != null) {
            setData(x, y, z, new TileWrapper(tile));
        }
    }

    @Override
    public <T> void setData(int x, int y, int z, T data) {
        setData(x, y, z, data, isCanopy(x, y, z), waterRule);
    }

    private void setData(int x, int y, int z, Object data, boolean canopy, ObjectWaterRule rule) {
        if (data == null || y < 0 || y >= worldHeight
                || protectsSubterrain(x, y, z)) {
            return;
        }
        if (data instanceof NativeBlockState state && (!canSetBlock(x, y, z) || hydrologyKeeps(x, y, z, state.isSolid(), rule))) {
            return;
        }
        if (data instanceof MatterCavern && (hasProtectedHydrology(x, y, z) || hydrologyKeeps(x, y, z, false, rule))) {
            return;
        }
        overlay.add(x, y, z, data, false, canopy, rule);
    }

    @Override
    public <T> @Nullable T getDataIfPresent(int x, int y, int z, Class<T> type) {
        int deciding = overlay.deciding(overlay.last(x, y, z), type);
        return deciding == PlacementOverlay.NONE
                ? writer.getPrerequisiteDataIfPresent(x, y, z, type)
                : type.cast(overlay.value(deciding, type));
    }

    @Override
    public byte[] getCarvedColumn(int x, int z, int height) {
        int cappedHeight = Math.min(Math.max(height, 0), worldHeight);
        byte[] carved = writer.getPrerequisiteCarvedColumn(x, z, cappedHeight);
        if (carved.length != cappedHeight) {
            byte[] resized = new byte[cappedHeight];
            System.arraycopy(carved, 0, resized, 0, Math.min(carved.length, cappedHeight));
            carved = resized;
        } else {
            carved = carved.clone();
        }
        if (!overlay.mayHold(x, z)) {
            return carved;
        }
        for (int y = 0; y < cappedHeight; y++) {
            byte carving = carving(overlay.last(x, y, z));
            if (carving != UNTOUCHED) {
                carved[y] = carving;
            }
        }
        return carved;
    }

    @Override
    public Engine getEngine() {
        return writer.getEngine();
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private boolean isDestination(int x, int z) {
        return (x >> 4) == destinationChunkX && (z >> 4) == destinationChunkZ;
    }

    private boolean canSetBlock(int x, int y, int z) {
        if (y < 0 || y >= worldHeight) {
            return false;
        }
        if (y == 0 && writer.getEngine().getDimension().isBedrock()) {
            return false;
        }
        return !hasProtectedHydrology(x, y, z)
                && !protectsSubterrain(x, y, z);
    }

    private boolean hydrologyKeeps(int x, int y, int z, boolean solid, ObjectWaterRule rule) {
        if (waterVeto == null) {
            waterVeto = ObjectHydrologyVeto.of(getEngine());
        }
        return waterVeto.keeps(x, y, z, solid, rule);
    }

    private boolean protectsSubterrain(int x, int y, int z) {
        if (subterrainKnown && x == subterrainX && y == subterrainY && z == subterrainZ) {
            return subterrainProtects;
        }
        Engine engine = getEngine();
        boolean protects = engine != null && SubterrainRasterizer.protectsPlacement(engine.getSubterrainCell(x, y, z));
        subterrainX = x;
        subterrainY = y;
        subterrainZ = z;
        subterrainProtects = protects;
        subterrainKnown = true;
        return protects;
    }

    private boolean hasProtectedHydrology(int x, int y, int z) {
        return getDataIfPresent(x, y, z, HydrologyCaveCell.class) != null;
    }

    record PlacementRange(int start, int end) {
    }

    record DataKey(int x, int y, int z, Class<?> type) {
    }

    sealed interface Mutation permits SetMutation, CustomBlockMutation {
        int x();

        int z();

        DataKey key();

        boolean canopy();
    }

    record SetMutation(DataKey key, Object value, boolean canopy) implements Mutation {
        @Override
        public int x() {
            return key.x();
        }

        @Override
        public int z() {
            return key.z();
        }
    }

    record CustomBlockMutation(DataKey key, NativeBlockState state, boolean canopy) implements Mutation {
        @Override
        public int x() {
            return key.x();
        }

        @Override
        public int z() {
            return key.z();
        }
    }
}
