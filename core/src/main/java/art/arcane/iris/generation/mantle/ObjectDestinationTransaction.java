package art.arcane.iris.generation.mantle;

import art.arcane.iris.integration.Identifier;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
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
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ObjectDestinationTransaction implements ObjectPassPlacer {
    private static final Object CLEARED = new Object();

    private final MantleWriter writer;
    private final int destinationChunkX;
    private final int destinationChunkZ;
    private final int worldHeight;
    private final MutationLog log = new MutationLog();
    private final List<PlacementRange> placements = new ArrayList<>();
    private final Long2ObjectOpenHashMap<Int2ObjectOpenHashMap<OverlayCell>> overlay;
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
        this.overlay = new Long2ObjectOpenHashMap<>();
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
            takeBack(checkpoint);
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
            if (log.value(index) instanceof String
                    && overlayCell(log.x(index), log.y(index), log.z(index)).block instanceof NativeBlockState state && B.isSolidPlant(state)) {
                return true;
            }
        }
        return false;
    }

    /** Leaves no trace of what was written since, so that the next object neither leans on it nor gives way to it. */
    private void takeBack(int checkpoint) {
        ReferenceOpenHashSet<OverlayCell> taken = new ReferenceOpenHashSet<>();
        for (int index = checkpoint; index < log.size(); index++) {
            OverlayCell cell = overlayCell(log.x(index), log.y(index), log.z(index));
            if (taken.add(cell)) {
                cell.clear();
            }
        }
        log.truncate(checkpoint);
        for (int index = 0; index < checkpoint; index++) {
            OverlayCell cell = overlayCell(log.x(index), log.y(index), log.z(index));
            if (taken.contains(cell)) {
                cell.write(log.value(index), log.custom(index));
            }
        }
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
        CommitJournal journal = new CommitJournal();
        try {
            for (int position = 0; position < log.size(); position++) {
                int x = log.x(position);
                int z = log.z(position);
                if (!isDestination(x, z)) {
                    continue;
                }
                int y = log.y(position);
                Object value = log.value(position);
                boolean custom = log.custom(position);
                Class<?> type = log.type(position);
                if (!journal.captured(x, y, z, type)) {
                    journal.capture(x, y, z, type, publishedOrCleared(x, y, z, type));
                }
                if (type == NativeBlockState.class) {
                    captureCleared(journal, x, y, z, TileWrapper.class);
                    captureCleared(journal, x, y, z, TreeBlockMaterial.class);
                    if (!journal.captured(x, y, z, Identifier.class)) {
                        Identifier identifier = writer.getDataIfPresent(x, y, z, Identifier.class);
                        if (identifier != null || custom) {
                            journal.capture(x, y, z, Identifier.class, identifier == null ? CLEARED : identifier);
                        }
                    }
                }
                if (custom) {
                    writer.set(x, y, z, (NativeBlockState) value);
                } else {
                    writer.setData(x, y, z, value);
                }
            }
        } catch (Throwable failure) {
            journal.rollback(failure);
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Object destination publication failed", failure);
        }
    }

    /** Keeps what a block write is about to clear without naming it. */
    private void captureCleared(CommitJournal journal, int x, int y, int z, Class<?> type) {
        if (journal.captured(x, y, z, type)) {
            return;
        }
        Object value = writer.getDataIfPresent(x, y, z, type);
        if (value != null) {
            journal.capture(x, y, z, type, value);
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
            writableCell(x, y, z).write(state, true);
            log.add(x, y, z, state, true, canopy, rule);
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
        OverlayCell cell = overlayCell(x, y, z);
        Object value = cell == null ? null : cell.block;
        if (value == CLEARED) {
            return EngineMantle.AIR.get();
        }
        return value instanceof NativeBlockState state
                ? state
                : writer.getPrerequisiteBlock(x, y, z);
    }

    @Override
    public boolean isPreventingDecay() {
        return writer.isPreventingDecay();
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        OverlayCell cell = overlayCell(x, y, z);
        if (cell == null) {
            return writer.isPrerequisiteCarved(x, y, z);
        }
        Object block = cell.block;
        if (block instanceof NativeBlockState state && !state.isAir() && !state.isFluid()) {
            return false;
        }
        Object hydrologyValue = cell.hydrology;
        if (hydrologyValue instanceof HydrologyCaveCell hydrology) {
            return hydrology.carves();
        }
        Object cavern = cell.cavern;
        return cavern == null ? writer.isPrerequisiteCarved(x, y, z) : cavern != CLEARED;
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
        writableCell(x, y, z).write(data, false);
        log.add(x, y, z, data, false, canopy, rule);
    }

    @Override
    public <T> @Nullable T getDataIfPresent(int x, int y, int z, Class<T> type) {
        OverlayCell cell = overlayCell(x, y, z);
        Object value = cell == null ? null : cell.get(type);
        if (value == CLEARED) {
            return null;
        }
        if (value != null) {
            return type.cast(value);
        }
        return writer.getPrerequisiteDataIfPresent(x, y, z, type);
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
        Int2ObjectOpenHashMap<OverlayCell> column = overlay.get(columnKey(x, z));
        if (column == null) {
            return carved;
        }
        for (Int2ObjectMap.Entry<OverlayCell> entry : column.int2ObjectEntrySet()) {
            int y = entry.getIntKey();
            if (y >= cappedHeight) {
                continue;
            }
            OverlayCell cell = entry.getValue();
            if (cell.block instanceof NativeBlockState state && !state.isAir() && !state.isFluid()) {
                carved[y] = 0;
            } else if (cell.hydrology instanceof HydrologyCaveCell hydrology) {
                carved[y] = hydrology.carves() ? (byte) 1 : 0;
            } else if (cell.cavern != null) {
                carved[y] = cell.cavern == CLEARED ? (byte) 0 : (byte) 1;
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

    private OverlayCell overlayCell(int x, int y, int z) {
        Int2ObjectOpenHashMap<OverlayCell> column = overlay.get(columnKey(x, z));
        return column == null ? null : column.get(y);
    }

    private OverlayCell writableCell(int x, int y, int z) {
        long coordinate = columnKey(x, z);
        Int2ObjectOpenHashMap<OverlayCell> column = overlay.get(coordinate);
        if (column == null) {
            column = new Int2ObjectOpenHashMap<>(4);
            overlay.put(coordinate, column);
        }
        OverlayCell cell = column.get(y);
        if (cell == null) {
            cell = new OverlayCell();
            column.put(y, cell);
        }
        return cell;
    }

    private Object publishedOrCleared(int x, int y, int z, Class<?> type) {
        Object value = writer.getDataIfPresent(x, y, z, type);
        return value == null ? CLEARED : value;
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

    private final class CommitJournal {
        private final Reference2IntOpenHashMap<Class<?>> typeIds = new Reference2IntOpenHashMap<>();
        private final LongOpenHashSet keys = new LongOpenHashSet();
        private final ArrayList<Original> originals = new ArrayList<>();

        private long key(int x, int y, int z, Class<?> type) {
            int typeId = typeIds.computeIfAbsent(type, (Class<?> ignored) -> typeIds.size());
            return ((long) typeId << 32) | ((long) y << 8) | ((long) (z & 15) << 4) | (x & 15);
        }

        private boolean captured(int x, int y, int z, Class<?> type) {
            return keys.contains(key(x, y, z, type));
        }

        private void capture(int x, int y, int z, Class<?> type, Object value) {
            if (keys.add(key(x, y, z, type))) {
                originals.add(new Original(x, y, z, type, value));
            }
        }

        private void rollback(Throwable failure) {
            for (int index = originals.size() - 1; index >= 0; index--) {
                Original original = originals.get(index);
                try {
                    writer.restoreData(original.x(), original.y(), original.z(), original.type(),
                            original.value() == CLEARED ? null : original.value());
                } catch (Throwable rollbackFailure) {
                    if (rollbackFailure != failure) {
                        failure.addSuppressed(rollbackFailure);
                    }
                }
            }
        }
    }

    private record Original(int x, int y, int z, Class<?> type, Object value) {
    }

    private static final class OverlayCell {
        private Object block;
        private Object hydrology;
        private Object cavern;
        private Object identifier;
        private Object tile;
        private Object string;
        private Object treeMaterial;
        private Map<Class<?>, Object> other;

        private Object get(Class<?> type) {
            if (type == NativeBlockState.class) {
                return block;
            }
            if (type == HydrologyCaveCell.class) {
                return hydrology;
            }
            if (type == MatterCavern.class) {
                return cavern;
            }
            if (type == Identifier.class) {
                return identifier;
            }
            if (type == TileWrapper.class) {
                return tile;
            }
            if (type == String.class) {
                return string;
            }
            if (type == TreeBlockMaterial.class) {
                return treeMaterial;
            }
            return other == null ? null : other.get(type);
        }

        private void write(Object value, boolean custom) {
            if (value instanceof NativeBlockState state) {
                block = custom ? state.placementBaseState() : state;
                tile = CLEARED;
                treeMaterial = CLEARED;
                identifier = custom ? Identifier.fromString(state.deferredPlacementKey()) : CLEARED;
            } else {
                put(value.getClass(), value);
            }
        }

        private void clear() {
            block = null;
            hydrology = null;
            cavern = null;
            identifier = null;
            tile = null;
            string = null;
            treeMaterial = null;
            other = null;
        }

        private void put(Class<?> type, Object value) {
            if (type == HydrologyCaveCell.class) {
                hydrology = value;
            } else if (type == MatterCavern.class) {
                cavern = value;
            } else if (type == Identifier.class) {
                identifier = value;
            } else if (type == TileWrapper.class) {
                tile = value;
            } else if (type == String.class) {
                string = value;
            } else if (type == TreeBlockMaterial.class) {
                treeMaterial = value;
            } else {
                if (other == null) {
                    other = new HashMap<>();
                }
                other.put(type, value);
            }
        }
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
