package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.datapack.export.TemplateBlock;
import art.arcane.iris.pack.datapack.export.TemplateCell;
import art.arcane.iris.pack.datapack.export.TemplateEntity;
import art.arcane.iris.pack.datapack.export.compile.object.Cushions;
import art.arcane.iris.pack.datapack.export.TemplateVolume;
import art.arcane.iris.pack.datapack.export.TileEntityNbt;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.compile.object.WideObjectStructures;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.MissingBlockState;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

/** What one site of a layout writes, collected on level ground or, for an underground one, inside solid stone. */
final class LayoutCanvas implements IObjectPlacer {
    private static final VanillaBlockState AIR = VanillaBlockState.parse("minecraft:air");
    private static final int SOIL_LAYERS = 4;
    private static final Comparator<TemplateCell> ORDER = Comparator
            .comparingInt(TemplateCell::y)
            .thenComparingInt(TemplateCell::x)
            .thenComparingInt(TemplateCell::z);

    private final int ground;
    private final boolean underground;
    private final Function<String, Optional<VanillaBlockState>> states;
    private final NativeBlockState grass = B.getState("minecraft:grass_block");
    private final NativeBlockState dirt = B.getState("minecraft:dirt");
    private final NativeBlockState stone = B.getState("minecraft:stone");
    private final Map<TemplateCell, NativeBlockState> blocks = new HashMap<>();
    private final Map<TemplateCell, CompoundTag> tiles = new HashMap<>();
    private final List<TemplateEntity> entities = new ArrayList<>();

    /** @param states gives what the target version has for a block */
    LayoutCanvas(int ground, boolean underground, Function<String, Optional<VanillaBlockState>> states) {
        this.ground = ground;
        this.underground = underground;
        this.states = states;
    }

    boolean isEmpty() {
        return blocks.isEmpty();
    }

    /** What the site wrote here; null where it leaves the world alone. */
    NativeBlockState written(TemplateCell cell) {
        return blocks.get(cell);
    }

    void hold(TemplateCell cell, CompoundTag tile) {
        tiles.put(cell, tile);
    }

    void settle(TemplateCell cell, VanillaBlockState block, List<CompoundTag> inhabitants) {
        inhabitants.forEach(nbt -> entities.add(new TemplateEntity(cell.x(), cell.y() + Cushions.height(nbt, block), cell.z(), nbt)));
    }

    /** Fills every block that has no contents yet with what {@code contents} gives for its state. */
    void fill(Function<VanillaBlockState, Optional<CompoundTag>> contents) {
        blocks.forEach((cell, state) -> {
            if (!tiles.containsKey(cell)) {
                vanilla(state).flatMap(contents).ifPresent(tile -> tiles.put(cell, tile));
            }
        });
    }

    /**
     * The site as a template that starts from a jigsaw block.
     *
     * @param anchorName the name of that block
     */
    Site site(String anchorName) {
        Map<TemplateCell, NativeBlockState> ordered = new TreeMap<>(ORDER);
        ordered.putAll(blocks);
        int lowX = Integer.MAX_VALUE;
        int lowZ = Integer.MAX_VALUE;
        int highX = Integer.MIN_VALUE;
        int highZ = Integer.MIN_VALUE;
        int lowY = underground ? Integer.MAX_VALUE : ground;
        int highY = underground ? Integer.MIN_VALUE : ground;
        TemplateCell anchor = null;
        for (TemplateCell cell : ordered.keySet()) {
            lowX = Math.min(lowX, cell.x());
            lowZ = Math.min(lowZ, cell.z());
            highX = Math.max(highX, cell.x());
            highZ = Math.max(highZ, cell.z());
            lowY = Math.min(lowY, cell.y());
            highY = Math.max(highY, cell.y());
            // An underground site is placed by the height of the block it starts from, so that is one on its own floor.
            if ((!underground || cell.y() == ground) && !tiles.containsKey(cell) && (anchor == null || distance(cell) < distance(anchor))
                    && vanilla(ordered.get(cell)).isPresent()) {
                anchor = cell;
            }
        }
        if (anchor == null) {
            return null;
        }
        List<TemplateBlock> placed = new ArrayList<>(ordered.size());
        List<TemplateCell> cleared = new ArrayList<>();
        for (Map.Entry<TemplateCell, NativeBlockState> entry : ordered.entrySet()) {
            TemplateCell cell = new TemplateCell(entry.getKey().x() - lowX, entry.getKey().y() - lowY, entry.getKey().z() - lowZ);
            Optional<VanillaBlockState> state = vanilla(entry.getValue());
            if (state.isEmpty()) {
                continue;
            }
            if (entry.getKey().equals(anchor)) {
                placed.add(WideObjectStructures.anchor(cell.x(), cell.y(), cell.z(), anchorName, state.get()));
            } else if (state.get().equals(AIR)) {
                cleared.add(cell);
            } else {
                placed.add(new TemplateBlock(cell.x(), cell.y(), cell.z(), state.get(), tiles.get(entry.getKey())));
            }
        }
        List<TemplateEntity> settled = new ArrayList<>(entities.size());
        for (TemplateEntity entity : entities) {
            settled.add(new TemplateEntity(entity.x() - lowX, entity.y() - lowY, entity.z() - lowZ, entity.nbt()));
        }
        int reach = Math.max(Math.max(anchor.x() - lowX, highX - anchor.x()), Math.max(anchor.z() - lowZ, highZ - anchor.z()));
        TemplateVolume volume = new TemplateVolume(highX - lowX + 1, highY - lowY + 1, highZ - lowZ + 1, placed, cleared, settled);
        return new Site(volume, underground ? 0 : ground - lowY, reach, ground - lowY, highY - ground);
    }

    private static long distance(TemplateCell cell) {
        return (long) cell.x() * cell.x() + (long) cell.z() * cell.z();
    }

    /** A block that is missing here counts as air, but still has to be reported. */
    Optional<VanillaBlockState> vanilla(NativeBlockState state) {
        return B.isAir(state) && !MissingBlockState.isPlaceholder(state) ? Optional.of(AIR) : states.apply(state.key());
    }

    @Override
    public void set(int x, int y, int z, NativeBlockState state) {
        TemplateCell cell = new TemplateCell(x, y, z);
        blocks.put(cell, state);
        tiles.remove(cell);
    }

    @Override
    public void setTile(int x, int y, int z, TileData tile) {
        TileEntityNbt.toNbt(tile.getMaterialKey(), tile.getProperties()).ifPresent(nbt -> tiles.put(new TemplateCell(x, y, z), nbt));
    }

    /** Loot and markers are read from the objects once all of them are placed. */
    @Override
    public <T> void setData(int x, int y, int z, T data) {
    }

    @Override
    public <T> T getData(int x, int y, int z, Class<T> type) {
        return null;
    }

    @Override
    public NativeBlockState get(int x, int y, int z) {
        NativeBlockState state = blocks.get(new TemplateCell(x, y, z));
        return state == null ? getTerrain(x, y, z) : state;
    }

    @Override
    public NativeBlockState getTerrain(int x, int y, int z) {
        if (underground || y <= ground - SOIL_LAYERS) {
            return stone;
        }
        return y > ground ? B.getAirState() : y == ground ? grass : dirt;
    }

    @Override
    public int getHighest(int x, int z, IrisData data) {
        return ground;
    }

    @Override
    public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        return ground;
    }

    @Override
    public boolean isPreventingDecay() {
        return true;
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        return false;
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return get(x, y, z).isSolid();
    }

    @Override
    public boolean isUnderwater(int x, int z) {
        return false;
    }

    @Override
    public int getFluidHeight() {
        return Integer.MIN_VALUE;
    }

    @Override
    public boolean isDebugSmartBore() {
        return false;
    }

    @Override
    public Engine getEngine() {
        return null;
    }

    /**
     * @param buried how many of the lowest layers lie below the ground
     * @param reach  how far the site reaches from the block it starts from
     * @param below  how many layers it has below its floor
     * @param above  how many above it
     */
    record Site(TemplateVolume volume, int buried, int reach, int below, int above) {
    }
}
