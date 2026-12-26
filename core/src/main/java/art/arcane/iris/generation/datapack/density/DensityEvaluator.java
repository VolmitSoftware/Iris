package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.NoiseScratch;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.noise.Volume;

import java.util.Arrays;

/**
 * Runs a {@link DensityProgram} for whole volumes and for single blocks. The game has two formulas for many functions,
 * one for each, and they can differ in the last digit, so which one is asked for matters. One per thread.
 */
public final class DensityEvaluator {
    private final DensityProgram program;
    private final Cell[] cells;
    private final FloatBuffers buffers = new FloatBuffers();
    private final NoiseScratch scratch = new NoiseScratch();
    private Beard beard;

    /** Without caching, functions marked as cached are calculated each time, which the game does outside of chunks. */
    public DensityEvaluator(DensityProgram program, boolean caching) {
        this.program = program;
        cells = new Cell[caching ? program.cells : 0];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = new Cell();
        }
    }

    /** Forgets the cached values. Belongs between two chunks. */
    public void clear() {
        for (Cell cell : cells) {
            cell.volume = null;
            cell.value = Float.NaN;
        }
    }

    /** Sets what {@code beardifier} gives from now on. Null gives 0 everywhere. */
    public void beard(Beard beard) {
        this.beard = beard;
    }

    /** Whether the last digit of a value can depend on which other blocks are asked for with it. */
    public boolean dependsOnExtent() {
        for (int code : program.codes) {
            if (code == DensityProgram.WARP || code == DensityProgram.WARP_FLAT) {
                return true;
            }
        }
        return false;
    }

    /** About how much memory it keeps for the next volume. */
    public long bytes() {
        return buffers.bytes();
    }

    public float[] take(int size) {
        return buffers.take(size);
    }

    public void give(float[] buffer) {
        buffers.give(buffer);
    }

    /** Writes the values of a volume to the start of {@code out}. */
    public void fill(int step, float[] out, Volume volume) {
        DensityProgram p = program;
        int size = volume.size();
        switch (p.codes[step]) {
            case DensityProgram.CONSTANT -> Arrays.fill(out, 0, size, p.low[step]);
            case DensityProgram.NOISE -> {
                DensityProgram.ScaledNoise noise = p.tables.noises()[p.extra[step]];
                noise.noise().fill(out, volume, noise.scaleXz(), noise.scaleY(), 1F, scratch);
            }
            case DensityProgram.SHIFTED_NOISE -> fillShifted(step, out, volume);
            case DensityProgram.TURNED_NOISE -> fillTurned(step, out, volume);
            case DensityProgram.ISLANDS -> fillIslands(out, volume);
            case DensityProgram.BEARD -> {
                Arrays.fill(out, 0, size, 0F);
                if (beard != null) {
                    beard.fill(out, volume);
                }
            }
            case DensityProgram.DISTANCE -> fillDistance(p.tables.distances()[p.extra[step]], out, volume);
            case DensityProgram.RAMP -> p.tables.ramps()[p.extra[step]].fill(out, volume);
            case DensityProgram.BLENDED -> {
                float[] lower = buffers.take(size);
                float[] upper = buffers.take(size);
                p.tables.blended()[p.extra[step]].fill(out, volume, lower, upper, scratch);
                buffers.give(upper);
                buffers.give(lower);
            }
            case DensityProgram.COMBINE -> {
                fill(p.first[step], out, volume);
                float[] right = buffers.take(size);
                fill(p.second[step], right, volume);
                DensityMath.combine(p.ops[step], out, right, size);
                buffers.give(right);
            }
            case DensityProgram.SPLINE -> fillSpline(p.tables.splines()[p.extra[step]], out, volume);
            case DensityProgram.LERP -> fillLerp(step, out, volume);
            case DensityProgram.CHOICE -> fillChoice(step, out, volume);
            case DensityProgram.INTERVALS -> fillIntervals(step, out, volume);
            case DensityProgram.CELL -> fillCell(step, out, volume);
            case DensityProgram.UPSCALE -> fillUpscaled(step, out, volume);
            case DensityProgram.NEAREST -> fillNearest(step, out, volume);
            case DensityProgram.SLICE_X, DensityProgram.SLICE_Y, DensityProgram.SLICE_Z, DensityProgram.SLICE_XZ -> fillSlice(step, out, volume);
            case DensityProgram.TOP_SURFACE -> fillSurface(step, out, volume);
            case DensityProgram.MOVE -> fill(p.first[step], out, new Volume(volume.sizeX(), volume.sizeY(), volume.sizeZ(),
                    volume.minX() + p.second[step], volume.minY() + p.third[step], volume.minZ() + p.extra[step], volume.stepX(),
                    volume.stepY(), volume.stepZ()));
            case DensityProgram.WARP_FLAT, DensityProgram.WARP -> fillWarped(step, out, volume);
            default -> {
                fill(p.first[step], out, volume);
                calculate(step, out, size);
            }
        }
    }

    private void calculate(int step, float[] out, int size) {
        DensityProgram p = program;
        float constant = p.low[step];
        switch (p.codes[step]) {
            case DensityProgram.UNARY -> DensityMath.unary(p.ops[step], out, size);
            case DensityProgram.ADD -> DensityMath.add(out, constant, size);
            case DensityProgram.SUBTRACT_FROM -> DensityMath.subtractFrom(constant, out, size);
            case DensityProgram.MULTIPLY -> DensityMath.multiply(out, constant, size);
            case DensityProgram.DIVIDE -> DensityMath.divide(constant, out, size);
            case DensityProgram.RAISE -> DensityMath.raise(out, constant, size);
            case DensityProgram.LOWER -> DensityMath.lower(out, constant, size);
            case DensityProgram.CLAMP -> DensityMath.clamp(out, constant, p.high[step], size);
            case DensityProgram.ROUND -> {
                for (int i = 0; i < size; i++) {
                    out[i] = DensityMath.rounded(p.ops[step], out[i]);
                }
            }
            case DensityProgram.POWER_OF -> {
                for (int i = 0; i < size; i++) {
                    out[i] = (float) Math.pow(constant, out[i]);
                }
            }
            case DensityProgram.POWER -> {
                for (int i = 0; i < size; i++) {
                    out[i] = (float) Math.pow(out[i], constant);
                }
            }
            default -> throw new IllegalStateException("Unknown step " + p.codes[step]);
        }
    }

    private void fillShifted(int step, float[] out, Volume volume) {
        DensityProgram p = program;
        DensityProgram.ScaledNoise noise = p.tables.noises()[p.extra[step]];
        NormalNoise source = noise.noise();
        int size = volume.size();
        fill(p.first[step], out, volume);
        float[] shiftY = p.second[step] < 0 ? null : buffers.take(size);
        if (shiftY != null) {
            fill(p.second[step], shiftY, volume);
        }
        float[] shiftZ = buffers.take(size);
        fill(p.third[step], shiftZ, volume);
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            double baseX = volume.blockX(x) * noise.scaleXz();
            for (int z = 0; z < volume.sizeZ(); z++) {
                double baseZ = volume.blockZ(z) * noise.scaleXz();
                for (int y = 0; y < volume.sizeY(); y++) {
                    double noiseY = volume.blockY(y) * noise.scaleY();
                    if (shiftY != null) {
                        noiseY += shiftY[index];
                    }
                    out[index] = source.get(baseX + out[index], noiseY, baseZ + shiftZ[index]);
                    index++;
                }
            }
        }
        buffers.give(shiftZ);
        if (shiftY != null) {
            buffers.give(shiftY);
        }
    }

    private void fillTurned(int step, float[] out, Volume volume) {
        DensityProgram.ScaledNoise noise = program.tables.noises()[program.extra[step]];
        Volume turned = new Volume(volume.sizeZ(), volume.sizeX(), 1, volume.minZ(), volume.minX(), 0, volume.stepZ(), volume.stepX(), 1);
        float[] values = buffers.take(turned.size());
        noise.noise().fill(values, turned, noise.scaleXz(), noise.scaleY(), 4F, scratch);
        int height = volume.sizeY();
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            for (int z = 0; z < volume.sizeZ(); z++) {
                Arrays.fill(out, index, index + height, values[turned.index(z, x, 0)]);
                index += height;
            }
        }
        buffers.give(values);
    }

    private void fillIslands(float[] out, Volume volume) {
        int height = volume.sizeY();
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            for (int z = 0; z < volume.sizeZ(); z++) {
                Arrays.fill(out, index, index + height, program.tables.islands().get(volume.blockX(x), volume.blockZ(z)));
                index += height;
            }
        }
    }

    private static void fillDistance(DensityDetail.Distance distance, float[] out, Volume volume) {
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            for (int z = 0; z < volume.sizeZ(); z++) {
                for (int y = 0; y < volume.sizeY(); y++) {
                    out[index++] = distance(distance, volume.blockX(x), volume.blockY(y), volume.blockZ(z));
                }
            }
        }
    }

    private static float distance(DensityDetail.Distance distance, int x, int y, int z) {
        return DensityMath.distance(distance.metric(), distance.x() - x, distance.y() - y, distance.z() - z);
    }

    private void fillSpline(SplineCurve curve, float[] out, Volume volume) {
        int size = volume.size();
        float[][] inputs = new float[curve.inputs.length][];
        // The first input that is asked for lies in the output, and each value of it is read before it is replaced.
        inputs[curve.input[0]] = out;
        fill(curve.inputs[curve.input[0]], out, volume);
        for (int i = 0; i < size; i++) {
            out[i] = spline(curve, 0, inputs, i, volume);
        }
        for (float[] input : inputs) {
            if (input != null && input != out) {
                buffers.give(input);
            }
        }
    }

    private float spline(SplineCurve curve, int part, float[][] inputs, int index, Volume volume) {
        int input = curve.input[part];
        float[] positions = inputs[input];
        if (positions == null) {
            positions = buffers.take(volume.size());
            fill(curve.inputs[input], positions, volume);
            inputs[input] = positions;
        }
        float at = positions[index];
        if (Float.isNaN(at)) {
            return Float.NaN;
        }
        int first = curve.start[part];
        int last = curve.end[part] - 1;
        if (at <= curve.location[first]) {
            return curve.extend(first, at, height(curve, first, inputs, index, volume));
        }
        if (at >= curve.location[last]) {
            return curve.extend(last, at, height(curve, last, inputs, index, volume));
        }
        int right = curve.above(part, at);
        float left = height(curve, right - 1, inputs, index, volume);
        return curve.between(right, at, left, height(curve, right, inputs, index, volume));
    }

    private float height(SplineCurve curve, int point, float[][] inputs, int index, Volume volume) {
        return curve.child[point] < 0 ? curve.value[point] : spline(curve, curve.child[point], inputs, index, volume);
    }

    private void fillLerp(int step, float[] out, Volume volume) {
        DensityProgram p = program;
        int size = volume.size();
        fill(p.first[step], out, volume);
        if (p.second[step] < 0) {
            float[] second = buffers.take(size);
            fill(p.third[step], second, volume);
            for (int i = 0; i < size; i++) {
                out[i] = DensityMath.blended(out[i], p.low[step], second[i]);
            }
            buffers.give(second);
            return;
        }
        float[] first = buffers.take(size);
        fill(p.second[step], first, volume);
        if (p.third[step] < 0) {
            for (int i = 0; i < size; i++) {
                out[i] = DensityMath.blended(out[i], first[i], p.high[step]);
            }
        } else {
            float[] second = buffers.take(size);
            fill(p.third[step], second, volume);
            for (int i = 0; i < size; i++) {
                out[i] = DensityMath.blended(out[i], first[i], second[i]);
            }
            buffers.give(second);
        }
        buffers.give(first);
    }

    private boolean isInside(int step, float value) {
        return value >= program.low[step] && value < program.high[step];
    }

    private void fillChoice(int step, float[] out, Volume volume) {
        DensityProgram p = program;
        int size = volume.size();
        float[] input = buffers.take(size);
        fill(p.first[step], input, volume);
        boolean inside = isInside(step, input[0]);
        fill(inside ? p.second[step] : p.third[step], out, volume);
        int i = 1;
        while (i < size && isInside(step, input[i]) == inside) {
            i++;
        }
        if (i < size) {
            float[] other = buffers.take(size);
            fill(inside ? p.third[step] : p.second[step], other, volume);
            for (; i < size; i++) {
                if (isInside(step, input[i]) != inside) {
                    out[i] = other[i];
                }
            }
            buffers.give(other);
        }
        buffers.give(input);
    }

    private void fillIntervals(int step, float[] out, Volume volume) {
        DensityProgram.Branches branches = program.tables.branches()[program.extra[step]];
        int size = volume.size();
        float[] input = buffers.take(size);
        fill(program.first[step], input, volume);
        float[][] results = new float[branches.steps().length][];
        int first = branches.choose(input[0]);
        results[first] = out;
        fill(branches.steps()[first], out, volume);
        for (int i = 1; i < size; i++) {
            int branch = branches.choose(input[i]);
            if (results[branch] == null) {
                results[branch] = buffers.take(size);
                fill(branches.steps()[branch], results[branch], volume);
            }
            out[i] = results[branch][i];
        }
        for (float[] result : results) {
            if (result != null && result != out) {
                buffers.give(result);
            }
        }
        buffers.give(input);
    }

    private void fillCell(int step, float[] out, Volume volume) {
        if (cells.length == 0) {
            fill(program.first[step], out, volume);
            return;
        }
        Cell cell = cells[program.extra[step]];
        int size = volume.size();
        if (!volume.equals(cell.volume)) {
            if (cell.values == null || cell.values.length < size) {
                if (cell.values != null) {
                    buffers.give(cell.values);
                }
                cell.values = buffers.take(size);
            }
            cell.volume = volume;
            fill(program.first[step], cell.values, volume);
        }
        System.arraycopy(cell.values, 0, out, 0, size);
    }

    private void fillUpscaled(int step, float[] out, Volume volume) {
        Upscaler upscaler = program.tables.upscalers()[program.extra[step]];
        Upscaler.Axis x = upscaler.planX(volume);
        Upscaler.Axis y = upscaler.planY(volume);
        Upscaler.Axis z = upscaler.planZ(volume);
        if (x != null && y != null && z != null) {
            upscale(upscaler, program.first[step], x, y, z, out, volume);
            return;
        }
        Volume blocks = Volume.blocks((volume.sizeX() - 1) * volume.stepX() + 1, (volume.sizeY() - 1) * volume.stepY() + 1,
                (volume.sizeZ() - 1) * volume.stepZ() + 1, volume.minX(), volume.minY(), volume.minZ());
        float[] values = buffers.take(blocks.size());
        upscale(upscaler, program.first[step], upscaler.planX(blocks), upscaler.planY(blocks), upscaler.planZ(blocks), values, blocks);
        int index = 0;
        for (int outX = 0; outX < volume.sizeX(); outX++) {
            for (int outZ = 0; outZ < volume.sizeZ(); outZ++) {
                for (int outY = 0; outY < volume.sizeY(); outY++) {
                    out[index++] = values[blocks.index(outX * volume.stepX(), outY * volume.stepY(), outZ * volume.stepZ())];
                }
            }
        }
        buffers.give(values);
    }

    private void upscale(Upscaler upscaler, int input, Upscaler.Axis x, Upscaler.Axis y, Upscaler.Axis z, float[] out, Volume volume) {
        if (x.aligned() && y.aligned() && z.aligned()) {
            fill(input, out, volume);
            return;
        }
        Volume grid = new Volume(x.samples(), y.samples(), z.samples(), x.firstBlock(), y.firstBlock(), z.firstBlock(), x.step(), y.step(),
                z.step());
        float[] corners = buffers.take(grid.size());
        fill(input, corners, grid);
        (upscaler.fits(x, y, z) ? upscaler : Upscaler.of(x, y, z)).fill(x, y, z, out, volume, corners, grid);
        buffers.give(corners);
    }

    private void fillNearest(int step, float[] out, Volume volume) {
        DensityDetail.Upscale sizes = program.tables.cellSizes()[program.extra[step]];
        int input = program.first[step];
        int sizeX = sizes.sizeX();
        int sizeY = sizes.sizeY();
        int sizeZ = sizes.sizeZ();
        if (volume.fitsGrid(sizeX, sizeY, sizeZ)) {
            fill(input, out, volume);
            return;
        }
        int minX = Math.floorDiv(volume.minX(), sizeX);
        int minY = Math.floorDiv(volume.minY(), sizeY);
        int minZ = Math.floorDiv(volume.minZ(), sizeZ);
        Volume grid = new Volume(Math.floorDiv(volume.maxX(), sizeX) - minX + 1, Math.floorDiv(volume.maxY(), sizeY) - minY + 1,
                Math.floorDiv(volume.maxZ(), sizeZ) - minZ + 1, minX * sizeX, minY * sizeY, minZ * sizeZ, sizeX, sizeY, sizeZ);
        float[] values = buffers.take(grid.size());
        fill(input, values, grid);
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            int cellX = Math.floorDiv(volume.blockX(x), sizeX) - minX;
            for (int z = 0; z < volume.sizeZ(); z++) {
                int column = grid.index(cellX, 0, Math.floorDiv(volume.blockZ(z), sizeZ) - minZ);
                for (int y = 0; y < volume.sizeY(); y++) {
                    out[index++] = values[column + Math.floorDiv(volume.blockY(y), sizeY) - minY];
                }
            }
        }
        buffers.give(values);
    }

    private void fillSlice(int step, float[] out, Volume volume) {
        int input = program.first[step];
        int at = program.extra[step];
        int size = volume.size();
        switch (program.codes[step]) {
            case DensityProgram.SLICE_X -> {
                Volume slice = new Volume(1, volume.sizeY(), volume.sizeZ(), at, volume.minY(), volume.minZ(), volume.stepX(), volume.stepY(),
                        volume.stepZ());
                fill(input, out, slice);
                Ramp.repeat(out, slice.size(), size);
            }
            case DensityProgram.SLICE_XZ -> {
                Volume slice = new Volume(1, volume.sizeY(), 1, at, volume.minY(), program.second[step], volume.stepX(), volume.stepY(),
                        volume.stepZ());
                fill(input, out, slice);
                Ramp.repeat(out, slice.size(), size);
            }
            case DensityProgram.SLICE_Y -> {
                int height = volume.sizeY();
                Volume slice = new Volume(volume.sizeX(), 1, volume.sizeZ(), volume.minX(), at, volume.minZ(), volume.stepX(), volume.stepY(),
                        volume.stepZ());
                if (height == 1) {
                    fill(input, out, slice);
                    return;
                }
                int columns = slice.size();
                float[] values = buffers.take(columns);
                fill(input, values, slice);
                for (int i = 0; i < columns; i++) {
                    Arrays.fill(out, i * height, (i + 1) * height, values[i]);
                }
                buffers.give(values);
            }
            default -> {
                int height = volume.sizeY();
                Volume slice = new Volume(volume.sizeX(), height, 1, volume.minX(), volume.minY(), at, volume.stepX(), volume.stepY(),
                        volume.stepZ());
                float[] values = buffers.take(slice.size());
                fill(input, values, slice);
                for (int i = 0; i < size; i += height) {
                    System.arraycopy(values, i / (height * volume.sizeZ()) * height, out, i, height);
                }
                buffers.give(values);
            }
        }
    }

    private void fillSurface(int step, float[] out, Volume volume) {
        fill(program.second[step], out, volume);
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            for (int z = 0; z < volume.sizeZ(); z++) {
                out[index] = surface(step, volume.blockX(x), volume.blockZ(z), out[index]);
                index++;
            }
        }
    }

    private int surface(int step, int x, int z, float upperBound) {
        int lowest = program.extra[step];
        int height = program.third[step];
        int top = (int) Math.floor(upperBound / height) * height;
        if (top <= lowest) {
            return lowest;
        }
        for (int y = top; y >= lowest; y -= height) {
            if (value(program.first[step], x, y, z) > 0F) {
                return y;
            }
        }
        return lowest;
    }

    private void fillWarped(int step, float[] out, Volume volume) {
        DensityProgram p = program;
        int size = volume.size();
        boolean flat = p.codes[step] == DensityProgram.WARP_FLAT;
        int[] x = new int[size];
        int[] y = new int[size];
        int[] z = new int[size];
        fill(p.second[step], out, volume);
        move(x, out, volume, 0);
        if (!flat) {
            fill(p.third[step], out, volume);
            move(y, out, volume, 1);
        }
        fill(p.extra[step], out, volume);
        move(z, out, volume, 2);
        int minX = min(x);
        int minY = min(y);
        int minZ = min(z);
        long sizeX = (long) max(x) - minX + 1L;
        long sizeY = (long) max(y) - minY + 1L;
        long sizeZ = (long) max(z) - minZ + 1L;
        int input = p.first[step];
        if (isScattered(sizeX, sizeY, sizeZ, size)) {
            for (int i = 0; i < size; i++) {
                out[i] = value(input, x[i], y[i], z[i]);
            }
            return;
        }
        Volume box = Volume.blocks((int) sizeX, (int) sizeY, (int) sizeZ, minX, minY, minZ);
        float[] values = buffers.take(box.size());
        fill(input, values, box);
        for (int i = 0; i < size; i++) {
            out[i] = values[box.index(x[i] - minX, y[i] - minY, z[i] - minZ)];
        }
        buffers.give(values);
    }

    /** Whether the blocks lie so far apart that the box around them holds sixteen times as many. */
    private static boolean isScattered(long sizeX, long sizeY, long sizeZ, int size) {
        try {
            long count = Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ);
            return count > Integer.MAX_VALUE || count > size * 16L;
        } catch (ArithmeticException tooLarge) {
            return true;
        }
    }

    private static void move(int[] into, float[] offsets, Volume volume, int axis) {
        int index = 0;
        for (int x = 0; x < volume.sizeX(); x++) {
            for (int z = 0; z < volume.sizeZ(); z++) {
                for (int y = 0; y < volume.sizeY(); y++) {
                    int block = axis == 0 ? volume.blockX(x) : axis == 1 ? volume.blockY(y) : volume.blockZ(z);
                    into[index] = block + (int) offsets[index];
                    index++;
                }
            }
        }
    }

    private static int min(int[] values) {
        int min = Integer.MAX_VALUE;
        for (int value : values) {
            min = Math.min(min, value);
        }
        return min;
    }

    private static int max(int[] values) {
        int max = Integer.MIN_VALUE;
        for (int value : values) {
            max = Math.max(max, value);
        }
        return max;
    }

    /** The value at one block. */
    public float value(int step, int x, int y, int z) {
        DensityProgram p = program;
        return switch (p.codes[step]) {
            case DensityProgram.CONSTANT -> p.low[step];
            case DensityProgram.NOISE -> {
                DensityProgram.ScaledNoise noise = p.tables.noises()[p.extra[step]];
                yield noise.noise().get(x * noise.scaleXz(), y * noise.scaleY(), z * noise.scaleXz());
            }
            case DensityProgram.SHIFTED_NOISE -> {
                DensityProgram.ScaledNoise noise = p.tables.noises()[p.extra[step]];
                double noiseX = x * noise.scaleXz() + value(p.first[step], x, y, z);
                double noiseY = p.second[step] < 0 ? y * noise.scaleY() : y * noise.scaleY() + value(p.second[step], x, y, z);
                yield noise.noise().get(noiseX, noiseY, z * noise.scaleXz() + value(p.third[step], x, y, z));
            }
            case DensityProgram.TURNED_NOISE -> {
                DensityProgram.ScaledNoise noise = p.tables.noises()[p.extra[step]];
                yield noise.noise().get(z * noise.scaleXz(), x * noise.scaleY(), 0D) * 4F;
            }
            case DensityProgram.ISLANDS -> p.tables.islands().get(x, z);
            case DensityProgram.BEARD -> beard == null ? 0F : beard.value(x, y, z);
            case DensityProgram.DISTANCE -> distance(p.tables.distances()[p.extra[step]], x, y, z);
            case DensityProgram.RAMP -> p.tables.ramps()[p.extra[step]].at(x, y, z);
            case DensityProgram.BLENDED -> p.tables.blended()[p.extra[step]].get(x, y, z);
            case DensityProgram.COMBINE -> combined(step, x, y, z);
            case DensityProgram.SPLINE -> splineValue(p.tables.splines()[p.extra[step]], x, y, z);
            case DensityProgram.LERP -> lerped(step, x, y, z);
            case DensityProgram.CHOICE -> value(isInside(step, value(p.first[step], x, y, z)) ? p.second[step] : p.third[step], x, y, z);
            case DensityProgram.INTERVALS -> {
                DensityProgram.Branches branches = p.tables.branches()[p.extra[step]];
                yield value(branches.steps()[branches.choose(value(p.first[step], x, y, z))], x, y, z);
            }
            case DensityProgram.CELL -> cellValue(step, x, y, z);
            case DensityProgram.UPSCALE -> upscaled(step, x, y, z);
            case DensityProgram.NEAREST -> {
                DensityDetail.Upscale sizes = p.tables.cellSizes()[p.extra[step]];
                yield value(p.first[step], Math.floorDiv(x, sizes.sizeX()) * sizes.sizeX(), Math.floorDiv(y, sizes.sizeY()) * sizes.sizeY(),
                        Math.floorDiv(z, sizes.sizeZ()) * sizes.sizeZ());
            }
            case DensityProgram.SLICE_X -> value(p.first[step], p.extra[step], y, z);
            case DensityProgram.SLICE_Y -> value(p.first[step], x, p.extra[step], z);
            case DensityProgram.SLICE_Z -> value(p.first[step], x, y, p.extra[step]);
            case DensityProgram.SLICE_XZ -> value(p.first[step], p.extra[step], y, p.second[step]);
            case DensityProgram.TOP_SURFACE -> surface(step, x, z, value(p.second[step], x, y, z));
            case DensityProgram.MOVE -> value(p.first[step], x + p.second[step], y + p.third[step], z + p.extra[step]);
            case DensityProgram.WARP_FLAT -> value(p.first[step], x + (int) value(p.second[step], x, y, z), 0,
                    z + (int) value(p.extra[step], x, y, z));
            case DensityProgram.WARP -> value(p.first[step], x + (int) value(p.second[step], x, y, z),
                    y + (int) value(p.third[step], x, y, z), z + (int) value(p.extra[step], x, y, z));
            default -> calculated(step, value(p.first[step], x, y, z));
        };
    }

    private float calculated(int step, float input) {
        DensityProgram p = program;
        float constant = p.low[step];
        return switch (p.codes[step]) {
            case DensityProgram.UNARY -> DensityMath.unary(p.ops[step], input);
            case DensityProgram.ADD -> input + constant;
            case DensityProgram.SUBTRACT_FROM -> constant - input;
            case DensityProgram.MULTIPLY -> input * constant;
            case DensityProgram.DIVIDE -> constant / input;
            case DensityProgram.RAISE -> Math.max(input, constant);
            case DensityProgram.LOWER -> Math.min(input, constant);
            case DensityProgram.CLAMP -> Math.clamp(input, constant, p.high[step]);
            case DensityProgram.ROUND -> DensityMath.rounded(p.ops[step], input);
            case DensityProgram.POWER_OF -> (float) Math.pow(constant, input);
            case DensityProgram.POWER -> (float) Math.pow(input, constant);
            default -> throw new IllegalStateException("Unknown step " + p.codes[step]);
        };
    }

    private float combined(int step, int x, int y, int z) {
        DensityOp op = program.ops[step];
        int right = program.second[step];
        float left = value(program.first[step], x, y, z);
        return switch (op) {
            case ADD -> left + value(right, x, y, z);
            case SUB -> left - value(right, x, y, z);
            case MUL -> left == 0F ? 0F : left * value(right, x, y, z);
            case DIV -> left == 0F ? 0F : left / value(right, x, y, z);
            case MIN -> left <= program.low[step] ? left : Math.min(left, value(right, x, y, z));
            case MAX -> left >= program.low[step] ? left : Math.max(left, value(right, x, y, z));
            case POW -> (float) Math.pow(left, value(right, x, y, z));
            default -> DensityMath.rounded(op, left, value(right, x, y, z));
        };
    }

    private float lerped(int step, int x, int y, int z) {
        DensityProgram p = program;
        float alpha = value(p.first[step], x, y, z);
        if (alpha == 1F) {
            return p.third[step] < 0 ? p.high[step] : value(p.third[step], x, y, z);
        }
        float first = p.second[step] < 0 ? p.low[step] : value(p.second[step], x, y, z);
        if (alpha == 0F) {
            return first;
        }
        return DensityMath.blended(alpha, first, p.third[step] < 0 ? p.high[step] : value(p.third[step], x, y, z));
    }

    private float splineValue(SplineCurve curve, int x, int y, int z) {
        float[] inputs = buffers.take(curve.inputs.length);
        Arrays.fill(inputs, 0, curve.inputs.length, Float.NaN);
        float value = splineValue(curve, 0, inputs, x, y, z);
        buffers.give(inputs);
        return value;
    }

    private float splineValue(SplineCurve curve, int part, float[] inputs, int x, int y, int z) {
        int input = curve.input[part];
        float at = inputs[input];
        if (Float.isNaN(at)) {
            at = value(curve.inputs[input], x, y, z);
            inputs[input] = at;
        }
        if (Float.isNaN(at)) {
            return Float.NaN;
        }
        int first = curve.start[part];
        int last = curve.end[part] - 1;
        if (at <= curve.location[first]) {
            return curve.extend(first, at, heightValue(curve, first, inputs, x, y, z));
        }
        if (at >= curve.location[last]) {
            return curve.extend(last, at, heightValue(curve, last, inputs, x, y, z));
        }
        int right = curve.above(part, at);
        float left = heightValue(curve, right - 1, inputs, x, y, z);
        return curve.between(right, at, left, heightValue(curve, right, inputs, x, y, z));
    }

    private float heightValue(SplineCurve curve, int point, float[] inputs, int x, int y, int z) {
        return curve.child[point] < 0 ? curve.value[point] : splineValue(curve, curve.child[point], inputs, x, y, z);
    }

    private float cellValue(int step, int x, int y, int z) {
        if (cells.length == 0) {
            return value(program.first[step], x, y, z);
        }
        Cell cell = cells[program.extra[step]];
        // The game packs a position into 26, 26 and 12 bits, so far heights share a key.
        long key = (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
        if (cell.key == key && !Float.isNaN(cell.value)) {
            return cell.value;
        }
        if (cell.volume != null) {
            int index = cell.volume.indexOfBlock(x, y, z);
            if (index >= 0) {
                return cell.values[index];
            }
        }
        float value = value(program.first[step], x, y, z);
        cell.key = key;
        cell.value = value;
        return value;
    }

    private float upscaled(int step, int x, int y, int z) {
        int input = program.first[step];
        Upscaler upscaler = program.tables.upscalers()[program.extra[step]];
        if (upscaler.isCorner(x, y, z)) {
            return value(input, x, y, z);
        }
        Volume grid = upscaler.cornersOf(x, y, z);
        float[] corners = buffers.take(grid.size());
        fill(input, corners, grid);
        float[] alongX = buffers.take(upscaler.layer());
        float[] alongZ = buffers.take(upscaler.column());
        float value = upscaler.value(x, y, z, corners, alongX, alongZ);
        buffers.give(alongZ);
        buffers.give(alongX);
        buffers.give(corners);
        return value;
    }

    private static final class Cell {
        private Volume volume;
        private float[] values;
        private long key;
        private float value = Float.NaN;
    }
}
