package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.random.GameRandom;

/** One octave of gradient noise in single precision. With a smear, Y moves in steps as in old terrain. */
public final class PerlinNoise {
    /** The largest value that the game assumes for its ranges. */
    static final float RANGE = 2F;
    private static final double PERIOD = 33554432D;
    private static final double HALF_PERIOD = Math.nextDown(16777216D);
    private static final float SMEAR_EPSILON = 1.0E-7F;
    private static final float[] GRADIENT_X = {1, -1, 1, -1, 1, -1, 1, -1, 0, 0, 0, 0, 1, 0, -1, 0};
    private static final float[] GRADIENT_Y = {1, 1, -1, -1, 0, 0, 0, 0, 1, -1, 1, -1, 1, -1, 1, -1};
    private static final float[] GRADIENT_Z = {0, 0, 0, 0, 1, 1, -1, -1, 1, 1, -1, -1, 0, 1, 0, -1};

    // Each entry holds the hash of its index and, in the high byte, the one of the next index.
    private final char[] hashes = new char[256];
    private final double offsetX;
    private final double offsetY;
    private final double offsetZ;
    private final double smear;

    public PerlinNoise(GameRandom random) {
        this(random, 0D);
    }

    PerlinNoise(GameRandom random, double smear) {
        this.smear = smear;
        offsetX = random.nextDouble() * 256D;
        offsetY = random.nextDouble() * 256D;
        offsetZ = random.nextDouble() * 256D;
        int[] order = shuffled(random);
        for (int i = 0; i < 256; i++) {
            hashes[i] = (char) (order[i] | order[i + 1 & 255] << 8);
        }
    }

    static int[] shuffled(GameRandom random) {
        int[] order = new int[256];
        for (int i = 0; i < 256; i++) {
            order[i] = i;
        }
        for (int i = 0; i < 256; i++) {
            int other = i + random.nextInt(256 - i);
            int swap = order[i];
            order[i] = order[other];
            order[other] = swap;
        }
        return order;
    }

    public float get(double blockX, double blockY, double blockZ) {
        double x = wrap(blockX) + offsetX;
        double y = wrap(blockY) + offsetY;
        double z = wrap(blockZ) + offsetZ;
        double floorX = Math.floor(x);
        double floorY = Math.floor(y);
        double floorZ = Math.floor(z);
        double insideY = y - floorY;
        float localX = (float) (x - floorX);
        float localY = smear == 0D ? (float) insideY : smeared(blockY, insideY);
        float localZ = (float) (z - floorZ);
        int cellY = (int) floorY;
        int cellZ = (int) floorZ;
        char[] hashes = this.hashes;
        int near = hashes[(int) floorX & 255];
        int nearRow = hashes[near + cellY & 255];
        int farRow = hashes[(near >>> 8) + cellY & 255];
        int h00 = hashes[nearRow + cellZ & 255];
        int h01 = hashes[(nearRow >>> 8) + cellZ & 255];
        int h10 = hashes[farRow + cellZ & 255];
        int h11 = hashes[(farRow >>> 8) + cellZ & 255];
        float backX = localX - 1F;
        float backY = localY - 1F;
        float backZ = localZ - 1F;
        float fadeX = fade(localX);
        float fadeY = fade((float) insideY);
        float front = lerp(fadeY,
                lerp(fadeX, dot(h00, localX, localY, localZ), dot(h10, backX, localY, localZ)),
                lerp(fadeX, dot(h01, localX, backY, localZ), dot(h11, backX, backY, localZ)));
        float back = lerp(fadeY,
                lerp(fadeX, dot(h00 >>> 8, localX, localY, backZ), dot(h10 >>> 8, backX, localY, backZ)),
                lerp(fadeX, dot(h01 >>> 8, localX, backY, backZ), dot(h11 >>> 8, backX, backY, backZ)));
        return lerp(fade(localZ), front, back);
    }

    private float smeared(double blockY, double insideY) {
        double limit = blockY >= 0D && blockY < insideY ? blockY : insideY;
        return (float) (insideY - Math.floor(limit / smear + SMEAR_EPSILON) * smear);
    }

    /** Adds the noise of a whole volume, times {@code amplitude}, to {@code out}. */
    void add(float[] out, Volume volume, double scaleXz, double scaleY, float amplitude, NoiseScratch scratch) {
        int sizeX = volume.sizeX();
        int sizeY = volume.sizeY();
        int sizeZ = volume.sizeZ();
        scratch.x.fill(sizeX, volume.minX(), volume.stepX(), scaleXz, offsetX);
        scratch.z.fill(sizeZ, volume.minZ(), volume.stepZ(), scaleXz, offsetZ);
        scratch.y.fill(sizeY, volume.minY(), volume.stepY(), scaleY, offsetY);
        if (smear != 0D) {
            smear(scratch.y, volume, scaleY);
        }
        int[] cellsY = scratch.y.cell;
        char[] hashes = this.hashes;
        int index = 0;
        for (int ix = 0; ix < sizeX; ix++) {
            float localX = scratch.x.relative[ix];
            float backX = localX - 1F;
            float fadeX = scratch.x.fade[ix];
            int near = hashes[scratch.x.cell[ix] & 255];
            for (int iz = 0; iz < sizeZ; iz++) {
                float localZ = scratch.z.relative[iz];
                float backZ = localZ - 1F;
                float fadeZ = scratch.z.fade[iz];
                int cellZ = scratch.z.cell[iz];
                int from = 0;
                while (from < sizeY) {
                    int cellY = cellsY[from];
                    int to = from + 1;
                    while (to < sizeY && cellsY[to] == cellY) {
                        to++;
                    }
                    int nearRow = hashes[near + cellY & 255];
                    int farRow = hashes[(near >>> 8) + cellY & 255];
                    int h00 = hashes[nearRow + cellZ & 255];
                    int h01 = hashes[(nearRow >>> 8) + cellZ & 255];
                    int h10 = hashes[farRow + cellZ & 255];
                    int h11 = hashes[(farRow >>> 8) + cellZ & 255];
                    addRun(out, index, from, to, scratch.y, amplitude, fadeX, fadeZ,
                            flat(h00, localX, localZ), GRADIENT_Y[h00 & 15], flat(h10, backX, localZ), GRADIENT_Y[h10 & 15],
                            flat(h01, localX, localZ), GRADIENT_Y[h01 & 15], flat(h11, backX, localZ), GRADIENT_Y[h11 & 15],
                            flat(h00 >>> 8, localX, backZ), GRADIENT_Y[h00 >>> 8 & 15], flat(h10 >>> 8, backX, backZ), GRADIENT_Y[h10 >>> 8 & 15],
                            flat(h01 >>> 8, localX, backZ), GRADIENT_Y[h01 >>> 8 & 15], flat(h11 >>> 8, backX, backZ), GRADIENT_Y[h11 >>> 8 & 15]);
                    index += to - from;
                    from = to;
                }
            }
        }
    }

    // The blocks of a column that lie in one cell share their corners.
    private static void addRun(float[] out, int index, int from, int to, NoiseScratch.Axis axis, float amplitude, float fadeX, float fadeZ,
                               float b000, float g000, float b100, float g100, float b010, float g010, float b110, float g110,
                               float b001, float g001, float b101, float g101, float b011, float g011, float b111, float g111) {
        float[] relative = axis.relative;
        float[] fades = axis.fade;
        int shift = index - from;
        for (int i = from; i < to; i++) {
            float localY = relative[i];
            float backY = localY - 1F;
            float fadeY = fades[i];
            float front = lerp(fadeY,
                    lerp(fadeX, b000 + g000 * localY, b100 + g100 * localY),
                    lerp(fadeX, b010 + g010 * backY, b110 + g110 * backY));
            float back = lerp(fadeY,
                    lerp(fadeX, b001 + g001 * localY, b101 + g101 * localY),
                    lerp(fadeX, b011 + g011 * backY, b111 + g111 * backY));
            out[shift + i] += amplitude * lerp(fadeZ, front, back);
        }
    }

    private void smear(NoiseScratch.Axis axis, Volume volume, double scaleY) {
        for (int i = 0; i < volume.sizeY(); i++) {
            double blockY = volume.blockY(i) * scaleY;
            double y = wrap(blockY) + offsetY;
            axis.relative[i] = smeared(blockY, y - Math.floor(y));
        }
    }

    static double wrap(double position) {
        return position >= -HALF_PERIOD && position < HALF_PERIOD ? position : position - Math.floor(position / PERIOD + 0.5D) * PERIOD;
    }

    static float fade(float value) {
        return value * value * value * (value * (value * 6F - 15F) + 10F);
    }

    private static float lerp(float alpha, float from, float to) {
        return from + alpha * (to - from);
    }

    private static float dot(int hash, float x, float y, float z) {
        int gradient = hash & 15;
        return GRADIENT_X[gradient] * x + GRADIENT_Y[gradient] * y + GRADIENT_Z[gradient] * z;
    }

    private static float flat(int hash, float x, float z) {
        int gradient = hash & 15;
        return GRADIENT_X[gradient] * x + GRADIENT_Z[gradient] * z;
    }
}
