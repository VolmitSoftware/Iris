package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.density.Beard;
import art.arcane.iris.generation.datapack.noise.Volume;

import java.util.List;

/** The ground that the game heaps up below structures and digs away inside of them, for one chunk. */
final class StructureGround implements Beard {
    private static final int CHUNK = 16;
    private static final int REACH = 12;
    private static final int KERNEL = 2 * REACH;
    private static final float BURY_REACH = 6F;
    private static final float[] WEIGHTS = weights();

    private final List<LandBeard.Piece> pieces;
    private final List<LandBeard.Junction> junctions;

    StructureGround(LandBeard beard, int chunkX, int chunkZ) {
        pieces = beard.pieces();
        int minX = chunkX * CHUNK;
        int minZ = chunkZ * CHUNK;
        // The game drops the others, although they would reach one block further.
        junctions = beard.junctions().stream().filter(junction -> junction.x() > minX - REACH && junction.z() > minZ - REACH
                && junction.x() < minX + CHUNK - 1 + REACH && junction.z() < minZ + CHUNK - 1 + REACH).toList();
    }

    private static float[] weights() {
        float[] weights = new float[KERNEL * KERNEL * KERNEL];
        for (int z = 0; z < KERNEL; z++) {
            for (int x = 0; x < KERNEL; x++) {
                for (int y = 0; y < KERNEL; y++) {
                    double height = y - REACH + 0.5D;
                    double distance = (double) (x - REACH) * (x - REACH) + height * height + (double) (z - REACH) * (z - REACH);
                    weights[(z * KERNEL + x) * KERNEL + y] = (float) Math.pow(Math.E, -distance / 16D);
                }
            }
        }
        return weights;
    }

    @Override
    public void fill(float[] out, Volume volume) {
        for (LandBeard.Piece piece : pieces) {
            int ground = piece.minY() + piece.groundDelta();
            Region region = Region.around(volume, piece.minX(), Math.min(piece.minY(), ground), piece.minZ(), piece.maxX(),
                    Math.max(piece.maxY(), ground), piece.maxZ());
            region.add(out, volume, (x, y, z) -> value(piece, x, y, z));
        }
        for (LandBeard.Junction junction : junctions) {
            Region region = Region.around(volume, junction.x(), junction.groundY(), junction.z(), junction.x(), junction.groundY(), junction.z());
            region.add(out, volume, (x, y, z) -> value(junction, x, y, z));
        }
    }

    @Override
    public float value(int x, int y, int z) {
        float sum = 0F;
        for (LandBeard.Piece piece : pieces) {
            sum += value(piece, x, y, z);
        }
        for (LandBeard.Junction junction : junctions) {
            sum += value(junction, x, y, z);
        }
        return sum;
    }

    private static float value(LandBeard.Junction junction, int x, int y, int z) {
        int height = y - junction.groundY();
        return heap(x - junction.x(), height, z - junction.z(), height) * 0.4F;
    }

    private static float value(LandBeard.Piece piece, int x, int y, int z) {
        int awayX = outside(piece.minX(), piece.maxX(), x);
        int awayZ = outside(piece.minZ(), piece.maxZ(), z);
        int ground = piece.minY() + piece.groundDelta();
        int height = y - ground;
        return switch (piece.adjustment()) {
            case NONE -> 0F;
            case BURY -> cover(awayX, height / 2F, awayZ);
            case BEARD_THIN -> heap(awayX, height, awayZ, height) * 0.8F;
            case BEARD_BOX -> heap(awayX, outside(ground, piece.maxY(), y), awayZ, height) * 0.8F;
            case ENCAPSULATE -> cover(awayX / 2F, outside(piece.minY(), piece.maxY(), y) / 2F, awayZ / 2F) * 0.8F;
        };
    }

    private static int outside(int min, int max, int at) {
        return Math.max(0, Math.max(min - at, at - max));
    }

    private static float cover(float x, float y, float z) {
        float distance = x * x + y * y + z * z;
        return distance >= BURY_REACH * BURY_REACH ? 0F : 1F - (float) Math.sqrt(distance) / BURY_REACH;
    }

    /** @param height how far the block lies above the ground of the structure */
    private static float heap(int x, int y, int z, int height) {
        int kernelX = x + REACH;
        int kernelY = y + REACH;
        int kernelZ = z + REACH;
        if (kernelX < 0 || kernelX >= KERNEL || kernelY < 0 || kernelY >= KERNEL || kernelZ < 0 || kernelZ >= KERNEL) {
            return 0F;
        }
        float middle = height + 0.5F;
        float distance = (float) x * x + middle * middle + (float) z * z;
        float value = -middle * (float) inverseRoot(distance / 2F) / 2F;
        return value * WEIGHTS[(kernelZ * KERNEL + kernelX) * KERNEL + kernelY];
    }

    /** The fast and slightly wrong one of the game. */
    private static double inverseRoot(double value) {
        double root = Double.longBitsToDouble(6910469410427058090L - (Double.doubleToRawLongBits(value) >> 1));
        return root * (1.5D - 0.5D * value * root * root);
    }

    @FunctionalInterface
    private interface Part {
        float at(int x, int y, int z);
    }

    /** The places of a volume that a box can change, the last ones not included. */
    private record Region(int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        private static Region around(Volume volume, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            return new Region(first(minX, volume.minX(), volume.stepX()), first(minY, volume.minY(), volume.stepY()),
                    first(minZ, volume.minZ(), volume.stepZ()), end(maxX, volume.minX(), volume.stepX(), volume.sizeX()),
                    end(maxY, volume.minY(), volume.stepY(), volume.sizeY()), end(maxZ, volume.minZ(), volume.stepZ(), volume.sizeZ()));
        }

        private static int first(int min, int start, int step) {
            return Math.max(Math.floorDiv(min - REACH - start, step), 0);
        }

        private static int end(int max, int start, int step, int size) {
            return Math.min(Math.floorDiv(max + REACH - start, step) + 1, size);
        }

        private void add(float[] out, Volume volume, Part part) {
            for (int x = fromX; x < toX; x++) {
                for (int z = fromZ; z < toZ; z++) {
                    int column = volume.index(x, 0, z);
                    for (int y = fromY; y < toY; y++) {
                        out[column + y] += part.at(volume.blockX(x), volume.blockY(y), volume.blockZ(z));
                    }
                }
            }
        }
    }
}
