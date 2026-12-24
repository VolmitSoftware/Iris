package art.arcane.iris.world.boat;

import java.util.List;

/** Block queries around a boat. Unloaded blocks report no collision and no water. */
public interface BoatTerrain {
    /** Collision boxes of one block in world coordinates. */
    List<Box> collision(int x, int y, int z);

    /** Water surface inside one block: 0 when dry, 1 when covered by more water. */
    double waterHeight(int x, int y, int z);

    /** Surface of the water column standing in this block, or negative infinity when the block is dry. */
    default double waterSurface(int x, int y, int z) {
        double surface = Double.NEGATIVE_INFINITY;
        for (int level = y; level < y + 32; level++) {
            double height = waterHeight(x, level, z);
            if (height > 0) {
                surface = level + height;
            }
            if (height < 1) {
                break;
            }
        }
        return surface;
    }

    boolean matches(int x, int y, int z, List<String> blocks);

    record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    }
}
