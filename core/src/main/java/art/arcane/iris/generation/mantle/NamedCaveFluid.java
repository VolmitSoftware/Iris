package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.volmlib.util.matter.MatterCavern;

/** Additional cavern liquid values. Existing values 0..3 retain their serialized meaning. */
public final class NamedCaveFluid {
    public static final byte WATER = 4;
    private static final byte POOL_DIMENSION = 5;
    private static final byte POOL_WATER = 6;
    private static final byte POOL_LAVA = 7;
    private static final int MAX_POOL_CELLS = 16;

    private NamedCaveFluid() {}

    static byte code(IrisCave.CaveFluid fluid, boolean supported) {
        return switch (fluid) {
            case DIMENSION -> supported ? POOL_DIMENSION : (byte) 1;
            case WATER -> supported ? POOL_WATER : WATER;
            case LAVA -> supported ? POOL_LAVA : (byte) 2;
        };
    }

    /** Whether a carved block holds a fluid, or may once its basin is checked. A value of 3 only keeps lava out. */
    static boolean holdsFluid(MatterCavern cell) {
        return !cell.isAir() && cell.getLiquid() != 3;
    }

    public static boolean requiresSupport(MatterCavern cell) {
        return cell != null && cell.getLiquid() >= POOL_DIMENSION && cell.getLiquid() <= POOL_LAVA;
    }

    @FunctionalInterface
    public interface Terrain {
        MatterCavern at(int x, int y, int z);
    }

    /** Check the entire shallow basin against completed terrain, including adjoining chunks. Bound the search
     * so even an open ocean cannot force unbounded traversal. Unknown terrain must be reported as open air. */
    public static MatterCavern resolve(MatterCavern cell, int x, int y, int z, Terrain terrain) {
        byte filled = switch (cell.getLiquid()) {
            case POOL_DIMENSION -> 1;
            case POOL_WATER -> WATER;
            case POOL_LAVA -> 2;
            default -> throw new IllegalArgumentException("Expected a pool candidate");
        };
        return new MatterCavern(true, cell.getCustomBiome(), contained(cell, x, y, z, terrain) ? filled : (byte) 3);
    }

    private static boolean contained(MatterCavern cell, int x, int y, int z, Terrain terrain) {
        if (y <= 1 || open(terrain.at(x, y - 1, z))) return false;
        int[] xs = new int[MAX_POOL_CELLS];
        int[] zs = new int[MAX_POOL_CELLS];
        xs[0] = x;
        zs[0] = z;
        int size = 1;
        for (int i = 0; i < size; i++) {
            if (open(terrain.at(xs[i], y - 1, zs[i]))) return false;
            directions:
            for (int direction = 0; direction < 4; direction++) {
                int nx = xs[i] + (direction == 0 ? 1 : direction == 1 ? -1 : 0);
                int nz = zs[i] + (direction == 2 ? 1 : direction == 3 ? -1 : 0);
                MatterCavern neighbor = terrain.at(nx, y, nz);
                if (!open(neighbor)) continue;
                if (neighbor.getLiquid() != cell.getLiquid()) return false;
                for (int seen = 0; seen < size; seen++) {
                    if (xs[seen] == nx && zs[seen] == nz) continue directions;
                }
                if (size == MAX_POOL_CELLS) return false;
                xs[size] = nx;
                zs[size++] = nz;
            }
        }
        return true;
    }

    private static boolean open(MatterCavern cavern) {
        return cavern != null && cavern.isCavern();
    }
}
