package art.arcane.iris.generation.datapack.carve;

import java.util.Arrays;

/** The blocks of one chunk that carvers take away. */
public final class CarvingMask {
    private static final int WIDTH = 16;

    private final int minY;
    private final int height;
    private final long[] bits;
    private int minX;
    private int minZ;
    private boolean empty = true;

    /** @param maxY the highest block that can be carved */
    CarvingMask(int minY, int maxY) {
        this.minY = minY;
        height = Math.max(maxY - minY + 1, 0);
        bits = new long[(WIDTH * WIDTH * height + 63) / 64];
    }

    void clear(int chunkX, int chunkZ) {
        minX = chunkX * WIDTH;
        minZ = chunkZ * WIDTH;
        if (!empty) {
            Arrays.fill(bits, 0L);
            empty = true;
        }
    }

    public boolean isEmpty() {
        return empty;
    }

    /** @param x the place in the chunk, from 0 to 15 */
    public boolean isCarved(int x, int blockY, int z) {
        int y = blockY - minY;
        if (y < 0 || y >= height) {
            return false;
        }
        int index = (x * WIDTH + z) * height + y;
        return (bits[index >> 6] >>> index & 1L) != 0L;
    }

    double middleX() {
        return minX + 8;
    }

    double middleZ() {
        return minZ + 8;
    }

    /** Whether a tunnel can still come to this chunk with the steps it has left. */
    boolean isInReach(double x, double z, int stepsLeft, float thickness) {
        double distanceX = x - middleX();
        double distanceZ = z - middleZ();
        double left = stepsLeft;
        double reach = thickness + 2F + 16F;
        return distanceX * distanceX + distanceZ * distanceZ - left * left <= reach * reach;
    }

    /** What of an ellipsoid stays, by the distance from its middle in radii. */
    interface Leftover {
        boolean stays(double x, double y, double z, int blockY);
    }

    void carve(double x, double y, double z, double radius, double radiusY, Leftover leftover) {
        double reach = 16D + radius * 2D;
        if (Math.abs(x - middleX()) > reach || Math.abs(z - middleZ()) > reach) {
            return;
        }
        int fromX = Math.max(floor(x - radius) - minX - 1, 0);
        int toX = Math.min(floor(x + radius) - minX, WIDTH - 1);
        int fromZ = Math.max(floor(z - radius) - minZ - 1, 0);
        int toZ = Math.min(floor(z + radius) - minZ, WIDTH - 1);
        int above = Math.max(floor(y - radiusY) - 1, minY);
        int top = Math.min(floor(y + radiusY) + 1, minY + height - 1);
        for (int blockX = fromX; blockX <= toX; blockX++) {
            double partX = (minX + blockX + 0.5D - x) / radius;
            for (int blockZ = fromZ; blockZ <= toZ; blockZ++) {
                double partZ = (minZ + blockZ + 0.5D - z) / radius;
                if (partX * partX + partZ * partZ >= 1D) {
                    continue;
                }
                int column = (blockX * WIDTH + blockZ) * height - minY;
                for (int blockY = top; blockY > above; blockY--) {
                    if (!leftover.stays(partX, (blockY - 0.5D - y) / radiusY, partZ, blockY)) {
                        int index = column + blockY;
                        bits[index >> 6] |= 1L << index;
                        empty = false;
                    }
                }
            }
        }
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
