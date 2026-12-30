package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.decoration.IrisWallDecorator;
import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;

import java.util.ArrayList;
import java.util.List;

/** The cave columns of one chunk and the solid blocks beside them, recorded before decorators change the chunk. */
final class CaveWalls implements IrisWallDecorator.Walls {
    private static final WallSide[] SIDES = WallSide.values();

    private final Hunk<NativeBlockState> output;
    private final CaveTerrainSnapshot terrain;
    private final SubterrainChunkCells cells;
    private final BorderWalls border;
    private final int blockX;
    private final int blockZ;
    private final CarveColumnMask[] solid = new CarveColumnMask[256];
    private final int[] lowestFloors = new int[256];
    private final List<Column> columns = new ArrayList<>();

    CaveWalls(Hunk<NativeBlockState> output, CaveTerrainSnapshot terrain, SubterrainChunkCells cells, BorderWalls border,
              int blockX, int blockZ) {
        this.output = output;
        this.terrain = terrain;
        this.cells = cells;
        this.border = border;
        this.blockX = blockX;
        this.blockZ = blockZ;
        for (int index = 0; index < solid.length; index++) {
            solid[index] = new CarveColumnMask();
        }
    }

    /** Takes the solid blocks of a column. */
    CarveColumnMask solid(int x, int z) {
        return solid[PowerOfTwoCoordinates.packLocal16(x, z)];
    }

    /** Columns of the same x and z must come in from the lowest to the highest. */
    void addColumn(int x, int z, int floor, int ceiling) {
        int index = PowerOfTwoCoordinates.packLocal16(x, z);
        if (lowestFloors[index] == 0) {
            lowestFloors[index] = floor;
        }
        columns.add(new Column(x, z, floor, ceiling));
    }

    List<Column> columns() {
        return columns;
    }

    /**
     * Interior walls come from the frozen solid rows of the four adjacent columns.
     * Borders still need the neighbour's mantle face and the usual passage check.
     */
    long candidates(int x, int z, int word) {
        if (x == 0 || z == 0 || x == 15 || z == 15) return -1L;
        int column = PowerOfTwoCoordinates.packLocal16(x, z);
        return solid[column - 1].rows(word) | solid[column + 1].rows(word)
                | solid[column - 16].rows(word) | solid[column + 16].rows(word);
    }

    boolean allows(int x, int y, int z) {
        return x == 0 || z == 0 || x == 15 || z == 15 ? sides(x, y, z) != 0 : !isPassage(x, y, z);
    }

    @Override
    public int sides(int x, int y, int z) {
        int sides = 0;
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
                : border.block(side, blockX + wallX, y, blockZ + wallZ, lowestFloors[PowerOfTwoCoordinates.packLocal16(x, z)],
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

    record Column(int x, int z, int floor, int ceiling) {
    }
}
