package art.arcane.iris.generation.datapack.noise;

/** A regular grid of blocks. Values lie by Y, then Z, then X. */
public record Volume(int sizeX, int sizeY, int sizeZ, int minX, int minY, int minZ, int stepX, int stepY, int stepZ) {
    public Volume {
        if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || stepX <= 0 || stepY <= 0 || stepZ <= 0) {
            throw new IllegalArgumentException("Sizes and steps of a volume must be positive");
        }
        if ((long) sizeX * sizeY * sizeZ > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Volume too large: " + sizeX + "x" + sizeY + "x" + sizeZ);
        }
    }

    public static Volume blocks(int sizeX, int sizeY, int sizeZ, int minX, int minY, int minZ) {
        return new Volume(sizeX, sizeY, sizeZ, minX, minY, minZ, 1, 1, 1);
    }

    public int size() {
        return sizeX * sizeY * sizeZ;
    }

    public int index(int x, int y, int z) {
        return y + (z + x * sizeZ) * sizeY;
    }

    public int blockX(int x) {
        return minX + x * stepX;
    }

    public int blockY(int y) {
        return minY + y * stepY;
    }

    public int blockZ(int z) {
        return minZ + z * stepZ;
    }

    public int maxX() {
        return blockX(sizeX - 1);
    }

    public int maxY() {
        return blockY(sizeY - 1);
    }

    public int maxZ() {
        return blockZ(sizeZ - 1);
    }

    /** The index of a block, or -1 when the grid does not hold it. */
    public int indexOfBlock(int x, int y, int z) {
        int relativeX = x - minX;
        int relativeY = y - minY;
        int relativeZ = z - minZ;
        if (relativeX < 0 || relativeY < 0 || relativeZ < 0) {
            return -1;
        }
        if (stepX != 1 || stepY != 1 || stepZ != 1) {
            if (relativeX % stepX != 0 || relativeY % stepY != 0 || relativeZ % stepZ != 0) {
                return -1;
            }
            relativeX /= stepX;
            relativeY /= stepY;
            relativeZ /= stepZ;
        }
        return relativeX < sizeX && relativeY < sizeY && relativeZ < sizeZ ? index(relativeX, relativeY, relativeZ) : -1;
    }

    public boolean fitsGrid(int gridX, int gridY, int gridZ) {
        return (sizeX == 1 || stepX % gridX == 0) && (sizeY == 1 || stepY % gridY == 0) && (sizeZ == 1 || stepZ % gridZ == 0)
                && Math.floorMod(minX, gridX) == 0 && Math.floorMod(minY, gridY) == 0 && Math.floorMod(minZ, gridZ) == 0;
    }
}
