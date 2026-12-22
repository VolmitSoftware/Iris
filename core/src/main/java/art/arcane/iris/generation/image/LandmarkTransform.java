package art.arcane.iris.generation.image;

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisStaticObjectRotation;

/** Quarter turns around the local origin, with positive Z pointing south. */
public record LandmarkTransform(int x, int z, IrisImageMapRotation rotation) {
    public int worldX(int u, int v) {
        return x + switch (rotation) {
            case DEG_0 -> u;
            case DEG_90 -> -v;
            case DEG_180 -> -u;
            case DEG_270 -> v;
        };
    }

    public int worldZ(int u, int v) {
        return z + switch (rotation) {
            case DEG_0 -> v;
            case DEG_90 -> u;
            case DEG_180 -> -v;
            case DEG_270 -> -u;
        };
    }

    public double localX(double worldX, double worldZ) {
        return switch (rotation) {
            case DEG_0 -> worldX - x;
            case DEG_90 -> worldZ - z;
            case DEG_180 -> x - worldX;
            case DEG_270 -> z - worldZ;
        };
    }

    public double localZ(double worldX, double worldZ) {
        return switch (rotation) {
            case DEG_0 -> worldZ - z;
            case DEG_90 -> x - worldX;
            case DEG_180 -> z - worldZ;
            case DEG_270 -> worldX - x;
        };
    }

    public IrisPosition position(IrisPosition local) {
        return new IrisPosition(worldX(local.getX(), local.getZ()), local.getY(), worldZ(local.getX(), local.getZ()));
    }

    public IrisObjectRotation orientation(IrisStaticObjectRotation local) {
        // Object rotation uses the opposite sign for positive yaw.
        return new IrisStaticObjectRotation().setX(local.getX()).setZ(local.getZ())
                .setY((local.getY() - rotation.ordinal() * 90) % 360).toRotation();
    }
}
