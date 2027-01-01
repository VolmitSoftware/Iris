package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.decoration.IrisWallDecorator;
import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.Arrays;

/** The cave columns of one chunk and the solid blocks beside them, recorded before decorators change the chunk. */
final class CaveWalls implements IrisWallDecorator.Walls {
    private static final WallSide[] SIDES = WallSide.values();
    private static final ScratchPool<Storage> STORAGE = new ScratchPool<>(Storage::new);
    private static final int EXPECTED_COLUMNS = 2048;
    private static final int CEILING_SHIFT = 8;
    private static final int FLOOR_SHIFT = 36;
    private static final int HEIGHT_MASK = (1 << (FLOOR_SHIFT - CEILING_SHIFT)) - 1;

    private final Hunk<NativeBlockState> output;
    private final CaveTerrainSnapshot terrain;
    private final SubterrainChunkCells cells;
    private final BorderWalls border;
    private final int blockX;
    private final int blockZ;
    /** Null once it is released, so that no late read sees the walls of another chunk. */
    private Storage storage;

    CaveWalls(Hunk<NativeBlockState> output, CaveTerrainSnapshot terrain, SubterrainChunkCells cells, BorderWalls border,
              int blockX, int blockZ) {
        this.output = output;
        this.terrain = terrain;
        this.cells = cells;
        this.border = border;
        this.blockX = blockX;
        this.blockZ = blockZ;
        this.storage = STORAGE.borrow();
    }

    /** Takes the solid blocks of a column. */
    CarveColumnMask solid(int x, int z) {
        return storage.solid[PowerOfTwoCoordinates.packLocal16(x, z)];
    }

    /** Columns of the same x and z must come in from the lowest to the highest. */
    void addColumn(int x, int z, int floor, int ceiling) {
        int index = PowerOfTwoCoordinates.packLocal16(x, z);
        if (storage.lowestFloors[index] == 0) {
            storage.lowestFloors[index] = floor;
        }
        storage.columns.add(((long) floor << FLOOR_SHIFT) | ((long) ceiling << CEILING_SHIFT) | index);
    }

    /** Visits the columns in the order they came in. */
    void forEachColumn(ColumnVisitor visitor) {
        LongArrayList columns = storage.columns;
        for (int i = 0; i < columns.size(); i++) {
            long column = columns.getLong(i);
            int index = (int) column & 255;
            visitor.visit(PowerOfTwoCoordinates.unpackLocal16X(index), PowerOfTwoCoordinates.unpackLocal16Z(index),
                    (int) (column >>> FLOOR_SHIFT), (int) (column >>> CEILING_SHIFT) & HEIGHT_MASK);
        }
    }

    /** Lends the storage to the next chunk. A chunk that fails keeps it, and the collector takes both. */
    void release() {
        Storage released = storage;
        if (released == null) {
            return;
        }
        storage = null;
        released.clear();
        STORAGE.release(released);
    }

    /**
     * Interior walls come from the frozen solid rows of the four adjacent columns.
     * Borders still need the neighbour's mantle face and the usual passage check.
     */
    long candidates(int x, int z, int word) {
        if (x == 0 || z == 0 || x == 15 || z == 15) return -1L;
        int column = PowerOfTwoCoordinates.packLocal16(x, z);
        CarveColumnMask[] solid = storage.solid;
        return solid[column - 1].rows(word) | solid[column + 1].rows(word)
                | solid[column - 16].rows(word) | solid[column + 16].rows(word);
    }

    boolean allows(int x, int y, int z) {
        return x == 0 || z == 0 || x == 15 || z == 15 ? sides(x, y, z) != 0 : !isPassage(x, y, z);
    }

    @Override
    public int sides(int x, int y, int z) {
        int sides = 0;
        CarveColumnMask[] solid = storage.solid;
        for (WallSide side : SIDES) {
            int wallX = x + side.offsetX();
            int wallZ = z + side.offsetZ();
            boolean wall = inside(wallX, wallZ)
                    ? solid[PowerOfTwoCoordinates.packLocal16(wallX, wallZ)].contains(y)
                    : border.mayStand(side, side.offsetX() == 0 ? x : z, y);
            if (wall) {
                sides |= side.bit();
            }
        }
        return sides != 0 && isPassage(x, y, z) ? 0 : sides;
    }

    @Override
    public NativeBlockState block(int x, int y, int z, WallSide side) {
        int wallX = x + side.offsetX();
        int wallZ = z + side.offsetZ();
        return inside(wallX, wallZ) ? output.getRaw(wallX, y, wallZ)
                : border.block(side, blockX + wallX, y, blockZ + wallZ, storage.lowestFloors[PowerOfTwoCoordinates.packLocal16(x, z)],
                terrain.composedCavern(x, y, z));
    }

    /** Gallery passages are cleared again after decorating. */
    private boolean isPassage(int x, int y, int z) {
        SubterrainCell cell = cells.cell(blockX + x, y, blockZ + z);
        return cell.owned() && cell.room().reservedPassage();
    }

    private static boolean inside(int x, int z) {
        return ((x | z) & ~15) == 0;
    }

    @FunctionalInterface
    interface ColumnVisitor {
        void visit(int x, int z, int floor, int ceiling);
    }

    /** Plain numbers only, so an idle one holds no chunk and no pack. */
    private static final class Storage {
        private final CarveColumnMask[] solid = new CarveColumnMask[256];
        private final int[] lowestFloors = new int[256];
        /** The place of a column in the low byte, then its ceiling and its floor. */
        private final LongArrayList columns = new LongArrayList(EXPECTED_COLUMNS);

        private Storage() {
            Arrays.setAll(solid, index -> new CarveColumnMask());
        }

        private void clear() {
            for (CarveColumnMask mask : solid) {
                mask.clear();
            }
            Arrays.fill(lowestFloors, 0);
            columns.clear();
        }
    }
}
