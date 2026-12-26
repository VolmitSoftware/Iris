package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.Volume;

/** Fills cells between sampled corners, in the order of operations that the game uses: along X, then Z, then Y. */
final class Upscaler {
    private final UpscaleMode modeX;
    private final UpscaleMode modeY;
    private final UpscaleMode modeZ;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final int samplesX;
    private final int samplesY;
    private final int samplesZ;
    private final int layer;
    private final float[][] weightsX;
    private final float[][] weightsY;
    private final float[][] weightsZ;

    private Upscaler(UpscaleMode modeX, int sizeX, UpscaleMode modeY, int sizeY, UpscaleMode modeZ, int sizeZ) {
        this.modeX = modeX;
        this.modeY = modeY;
        this.modeZ = modeZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        samplesX = modeX.samples();
        samplesY = modeY.samples();
        samplesZ = modeZ.samples();
        layer = samplesY * samplesZ;
        weightsX = modeX.weights(sizeX);
        weightsY = modeY.weights(sizeY);
        weightsZ = modeZ.weights(sizeZ);
    }

    static Upscaler of(DensityDetail.Upscale upscale) {
        return new Upscaler(upscale.modeX(), upscale.sizeX(), upscale.modeY(), upscale.sizeY(), upscale.modeZ(), upscale.sizeZ());
    }

    static Upscaler of(Axis x, Axis y, Axis z) {
        return new Upscaler(x.mode, x.cellSize, y.mode, y.cellSize, z.mode, z.cellSize);
    }

    /** Whether this fills the cells that the plan asks for. */
    boolean fits(Axis x, Axis y, Axis z) {
        return x.mode == modeX && y.mode == modeY && z.mode == modeZ && x.cellSize == sizeX && y.cellSize == sizeY && z.cellSize == sizeZ;
    }

    void fill(Axis x, Axis y, Axis z, float[] out, Volume volume, float[] corners, Volume grid) {
        float[] samples = new float[samplesX * layer];
        float[] alongX = new float[layer];
        float[] alongZ = new float[samplesY];
        for (int cellX = 0; cellX < x.cells; cellX++) {
            int outX = x.firstOutput + cellX * sizeX;
            for (int cellZ = 0; cellZ < z.cells; cellZ++) {
                int outZ = z.firstOutput + cellZ * sizeZ;
                for (int cellY = 0; cellY < y.cells; cellY++) {
                    gather(samples, corners, grid, cellX, cellY, cellZ);
                    fillCell(out, volume, outX, y.firstOutput + cellY * sizeY, outZ, samples, alongX, alongZ);
                }
            }
        }
    }

    private void gather(float[] samples, float[] corners, Volume grid, int cellX, int cellY, int cellZ) {
        int index = 0;
        for (int x = 0; x < samplesX; x++) {
            int cornerX = Math.min(cellX + x, grid.sizeX() - 1);
            for (int z = 0; z < samplesZ; z++) {
                int column = grid.index(cornerX, 0, Math.min(cellZ + z, grid.sizeZ() - 1));
                for (int y = 0; y < samplesY; y++) {
                    samples[index++] = corners[column + Math.min(cellY + y, grid.sizeY() - 1)];
                }
            }
        }
    }

    private void fillCell(float[] out, Volume volume, int outX, int outY, int outZ, float[] samples, float[] alongX, float[] alongZ) {
        int firstX = first(sizeX, outX);
        int firstY = first(sizeY, outY);
        int firstZ = first(sizeZ, outZ);
        int lastX = last(sizeX, outX, volume.sizeX());
        int lastY = last(sizeY, outY, volume.sizeY());
        int lastZ = last(sizeZ, outZ, volume.sizeZ());
        boolean stepped = modeZ == UpscaleMode.INTERPOLATE_LINEAR && modeY == UpscaleMode.NEAREST_NEIGHBOR;
        for (int x = firstX; x <= lastX; x++) {
            weigh(samples, weightsX[x], layer, alongX);
            for (int z = firstZ; z <= lastZ; z++) {
                if (stepped) {
                    alongZ[0] = alongX[0] + (alongX[1] - alongX[0]) * (1F / sizeZ) * z;
                } else {
                    weigh(alongX, weightsZ[z], samplesY, alongZ);
                }
                fillColumn(out, volume.index(outX + x, outY, outZ + z), alongZ, firstY, lastY);
            }
        }
    }

    private static int first(int size, int output) {
        return size == 1 ? 0 : Math.max(0, -output);
    }

    private static int last(int size, int output, int count) {
        return size == 1 ? 0 : Math.min(size, count - output) - 1;
    }

    private static void weigh(float[] samples, float[] weights, int stride, float[] into) {
        for (int i = 0; i < stride; i++) {
            into[i] = weigh(samples, weights, i, stride);
        }
    }

    private static float weigh(float[] samples, float[] weights, int first, int stride) {
        return switch (weights.length) {
            case 1 -> samples[first];
            case 2 -> weights[0] * samples[first] + weights[1] * samples[first + stride];
            default -> weights[0] * samples[first] + weights[1] * samples[first + stride] + weights[2] * samples[first + 2 * stride]
                    + weights[3] * samples[first + 3 * stride];
        };
    }

    private void fillColumn(float[] out, int start, float[] samples, int first, int last) {
        if (modeY == UpscaleMode.NEAREST_NEIGHBOR) {
            for (int y = first; y <= last; y++) {
                out[start + y] = samples[0];
            }
        } else if (modeY == UpscaleMode.INTERPOLATE_LINEAR) {
            float value = samples[0];
            float step = (samples[1] - value) * (1F / sizeY);
            for (int y = first; y <= last; y++) {
                out[start + y] = value + step * y;
            }
        } else {
            for (int y = first; y <= last; y++) {
                out[start + y] = weigh(samples, weightsY[y], 0, 1);
            }
        }
    }

    boolean isCorner(int blockX, int blockY, int blockZ) {
        return modeX.exact && modeY.exact && modeZ.exact && Math.floorMod(blockX, sizeX) == 0 && Math.floorMod(blockY, sizeY) == 0
                && Math.floorMod(blockZ, sizeZ) == 0;
    }

    /** The corners that one block needs. */
    Volume cornersOf(int blockX, int blockY, int blockZ) {
        return new Volume(samplesX, samplesY, samplesZ, (Math.floorDiv(blockX, sizeX) - modeX.before) * sizeX,
                (Math.floorDiv(blockY, sizeY) - modeY.before) * sizeY, (Math.floorDiv(blockZ, sizeZ) - modeZ.before) * sizeZ, sizeX, sizeY, sizeZ);
    }

    float value(int blockX, int blockY, int blockZ, float[] corners, float[] alongX, float[] alongZ) {
        weigh(corners, weightsX[Math.floorMod(blockX, sizeX)], layer, alongX);
        weigh(alongX, weightsZ[Math.floorMod(blockZ, sizeZ)], samplesY, alongZ);
        return weigh(alongZ, weightsY[Math.floorMod(blockY, sizeY)], 0, 1);
    }

    int layer() {
        return layer;
    }

    int column() {
        return samplesY;
    }

    Axis planX(Volume volume) {
        return plan(modeX, sizeX, volume.minX(), volume.sizeX(), volume.stepX());
    }

    Axis planY(Volume volume) {
        return plan(modeY, sizeY, volume.minY(), volume.sizeY(), volume.stepY());
    }

    Axis planZ(Volume volume) {
        return plan(modeZ, sizeZ, volume.minZ(), volume.sizeZ(), volume.stepZ());
    }

    /** Null when the cells do not line up with the samples that are asked for. */
    static Axis plan(UpscaleMode mode, int cellSize, int min, int size, int givenStep) {
        int step = size == 1 ? cellSize : givenStep;
        int max = min + (size - 1) * step;
        if (step % cellSize == 0 && min % cellSize == 0 && mode.exact) {
            return new Axis(UpscaleMode.NEAREST_NEIGHBOR, true, size, min, step, size, 0, 1);
        }
        if (cellSize % step != 0) {
            return null;
        }
        int firstCell = Math.floorDiv(min, cellSize);
        int lastCell = Math.floorDiv(max, cellSize);
        int firstSample = firstCell - mode.before;
        int lastSample = lastCell + Math.max(mode.after - (mode.exact && max % cellSize == 0 ? 1 : 0), 0);
        int offset = firstCell * cellSize - min;
        int cellOutput = cellSize;
        if (step != 1 && size != 1) {
            if (offset % step != 0) {
                return null;
            }
            offset /= step;
            cellOutput /= step;
        }
        return new Axis(mode, false, lastSample - firstSample + 1, firstSample * cellSize, cellSize, lastCell - firstCell + 1, offset, cellOutput);
    }

    /** Which corners are sampled along an axis, and which part of the output each cell fills. */
    record Axis(UpscaleMode mode, boolean aligned, int samples, int firstBlock, int step, int cells, int firstOutput, int cellSize) {
    }
}
