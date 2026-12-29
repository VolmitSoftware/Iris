package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/** OpenCL 1.2 through the system driver. All buffers belong to one in-order queue. */
final class OpenClGrid implements GridCompute.Device {
    private static final int DEVICE_NAME = 0x102b;
    private static final int DOUBLE_FP_CONFIG = 0x1032;
    private static final int UNIFIED_MEMORY = 0x1035;
    private static final long GPU = 4L;
    private static final long BYTES = (long) GridCompute.SURVEY_WORDS * Float.BYTES;
    private static final int MAX_DEVICES = 16;

    // Some devices flush subnormals to zero. Defer extreme inputs and their neighbours to Java.
    private static final String DRAINAGE = """
            #pragma OPENCL FP_CONTRACT OFF
            int exceptional(float h) {
                uint bits = as_uint(h) & 0x7fffffffu;
                return (bits != 0 && bits < 0x10000000u) || bits >= 0x7f000000u;
            }
            // CellHash.mix, with unsigned products for Java long wraparound.
            ulong avalanche(ulong v) {
                v = (v ^ (v >> 30)) * 0xbf58476d1ce4e5b9UL;
                v = (v ^ (v >> 27)) * 0x94d049bb133111ebUL;
                return v ^ (v >> 31);
            }
            long tie(ulong seed, int x, int z, int direction) {
                const ulong golden = 0x9e3779b97f4a7c15UL;
                ulong salt = 0x4438544945UL + direction;
                ulong layer = avalanche(avalanche(seed ^ golden) ^ avalanche(salt + golden));
                ulong column = avalanche(layer ^ avalanche((ulong)(long)x + golden));
                return as_long(avalanche(column ^ avalanche((ulong)(long)z + golden)));
            }
            __kernel void drainage(__global const float *height, __global int *out,
                                   int4 grid, int step, ulong seed) {
                int cell = get_global_id(0);
                int width = grid.z;
                int x = cell % width;
                int z = cell / width;
                float level = height[cell];
                int check = exceptional(level);
                int best = -1;
                int direction = -1;
                float slope = 0.0f;
                for (int j = -1; j <= 1; j++) {
                    if (z + j < 0 || z + j >= grid.w) continue;
                    for (int i = -1; i <= 1; i++) {
                        if (x + i < 0 || x + i >= width) continue;
                        int next = cell + j * width + i;
                        float neighbour = height[next];
                        check |= exceptional(neighbour);
                        float drop = level - neighbour;
                        if (drop <= 0.0f) continue;
                        float s = i && j ? drop * 0x1.6a09e6p-1f : drop;
                        if (s < slope) continue;
                        int d = (j + 1) * 3 + i + 1;
                        if (s == slope && best >= 0) {
                            int bx = as_int((uint)grid.x + (uint)x * (uint)step);
                            int bz = as_int((uint)grid.y + (uint)z * (uint)step);
                            if (tie(seed, bx, bz, d) >= tie(seed, bx, bz, direction)) continue;
                        }
                        best = next;
                        slope = s;
                        direction = d;
                    }
                }
                out[cell] = check ? -2 : best;
            }

            """;

    private static final String SHORELINE = """
            #pragma OPENCL EXTENSION cl_khr_fp64 : enable
            // Match FastNoiseDouble's 2D simplex corner order, gradient signs and rounding.
            double corner(ulong hash, double x, double z) {
                hash = hash * hash * hash * 60493UL;
                int index = (int)((hash ^ (hash >> 13)) & 7UL);
                int gx = index < 4 ? (index & 1 ? 1 : -1) : (index == 5 ? -1 : index == 7);
                int gz = index < 4 ? (index & 2 ? 1 : -1) : (index == 4 ? -1 : index == 6);
                double t = fmax(0.0, 0.5 - x * x - z * z);
                t *= t;
                return (t * t) * (x * gx + z * gz);
            }
            double simplex(ulong seed, double x, double z) {
                const double f = 0x1.76cf5d0b09954p-2;
                const double g = 0x1.b0cb174df99c8p-3;
                double t = (x + z) * f;
                long i = (long)floor(x + t);
                long j = (long)floor(z + t);
                t = (i + j) * g;
                double a = x - (i - t);
                double b = z - (j - t);
                int across = (int)(as_ulong(b - a) >> 63);
                ulong u = (ulong)i * 1619UL;
                ulong v = (ulong)j * 31337UL;
                double n0 = corner(seed ^ u ^ v, a, b);
                double n1 = corner(seed ^ (u + (across ? 1619UL : 0UL)) ^ (v + (across ? 0UL : 31337UL)),
                                   a - across + g, b - (1 - across) + g);
                double n2 = corner(seed ^ (u + 1619UL) ^ (v + 31337UL), a - 1.0 + 2.0 * g, b - 1.0 + 2.0 * g);
                return 50.0 * (n0 + n1 + n2 + 0.0);
            }
            __kernel void shoreline(__global float *out, int4 grid, ulong seed, double4 config, float roundness) {
                int cell = get_global_id(0);
                double x = (grid.x + cell % grid.z * grid.w) * config.w;
                double z = (grid.y + cell / grid.z * grid.w) * config.w;
                double a = simplex(seed, (x + config.x) * config.z, (z + config.y) * config.z);
                double b = simplex(seed, (x / 3.0 + config.x) * config.z, (z / 3.0 + config.y) * config.z);
                double value = clamp(0.7 * a + 0.3 * b, -1.0, 1.0);
                out[cell] = convert_float_rte(roundness * 0.5 * (1.0 + value));
            }
            """;

    private final Arena arena = Arena.ofShared();
    private final ArrayDeque<Runnable> releases = new ArrayDeque<>();
    private final Linker linker = Linker.nativeLinker();
    private SymbolLookup library;
    private String name;
    private MemorySegment queue;
    private MemorySegment kernel;
    private MemorySegment shoreline;
    private MemorySegment banks;
    private MemorySegment channels;
    private boolean exact;
    private MemorySegment tunnelFields;
    private MemorySegment tunnelBlocks;
    private MemorySegment parameters;
    private MemorySegment input;
    private MemorySegment output;
    private MemorySegment upload;
    private MemorySegment staging;
    private MemorySegment size;
    private MethodHandle write;
    private MethodHandle read;
    private MethodHandle argument;
    private MethodHandle dispatch;

    static GridCompute.Device open() {
        if (ADDRESS.byteSize() != Long.BYTES) {
            return null;
        }
        OpenClGrid grid = new OpenClGrid();
        boolean ready = false;
        try {
            ready = grid.initialize();
            return ready ? grid : null;
        } finally {
            if (!ready) {
                grid.close();
            }
        }
    }

    private boolean initialize() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        try {
            if (os.startsWith("windows")) {
                library = SymbolLookup.libraryLookup(Path.of(System.getenv("SystemRoot"), "System32", "OpenCL.dll"), arena);
            } else if (os.startsWith("mac")) {
                // dyld may serve the framework from its shared cache without a file on disk.
                library = SymbolLookup.libraryLookup("/System/Library/Frameworks/OpenCL.framework/OpenCL", arena);
            } else if (os.startsWith("linux")) {
                library = SymbolLookup.libraryLookup("libOpenCL.so.1", arena);
            } else {
                return false;
            }
        } catch (IllegalArgumentException absent) {
            return false;
        }
        MemorySegment device = device();
        if (device.equals(NULL)) {
            return false;
        }
        MemorySegment error = arena.allocate(JAVA_INT);
        MemorySegment context = create("Context", function("clCreateContext", ADDRESS,
                ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS), NULL, 1, arena.allocateFrom(ADDRESS, device), NULL, NULL, error);
        queue = create("CommandQueue", function("clCreateCommandQueue", ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS),
                context, device, 0L, error);
        // Apple's OpenCL compiler defines cl_khr_fp64 even on GPUs without doubles.
        // Ask the selected device before sending it any double-precision code.
        MemorySegment fp = arena.allocate(JAVA_LONG);
        MethodHandle query = function("clGetDeviceInfo", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS, ADDRESS);
        boolean doubles = (int) call(query, device, DOUBLE_FP_CONFIG, fp.byteSize(), fp, NULL) == 0 && fp.get(JAVA_LONG, 0) != 0;
        exact = doubles;
        MemorySegment source = arena.allocateFrom(DRAINAGE + BankKernel.SOURCE + (doubles ? SHORELINE + ChannelKernel.SOURCE + TunnelKernels.SOURCE : TunnelBounds.SOURCE));
        MemorySegment program = create("Program", function("clCreateProgramWithSource", ADDRESS,
                ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS), context, 1, arena.allocateFrom(ADDRESS, source), NULL, error);
        check(function("clBuildProgram", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                program, 0, NULL, NULL, NULL, NULL);
        MethodHandle createKernel = function("clCreateKernel", ADDRESS, ADDRESS, ADDRESS, ADDRESS);
        kernel = create("Kernel", createKernel, program, arena.allocateFrom("drainage"), error);
        banks = create("Kernel", createKernel, program, arena.allocateFrom("riverBanks"), error);
        channels = doubles ? create("Kernel", createKernel, program, arena.allocateFrom("channels"), error) : NULL;
        shoreline = doubles ? create("Kernel", createKernel, program, arena.allocateFrom("shoreline"), error) : NULL;
        MethodHandle buffer = function("clCreateBuffer", ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG, ADDRESS, ADDRESS);
        input = create("MemObject", buffer, context, 4L, BYTES, NULL, error);
        long resultBytes = doubles ? Math.max(BYTES, (long) TunnelProgram.Masks.wordsFor(TunnelProgram.REGION_CELLS) * Long.BYTES) : BYTES;
        output = create("MemObject", buffer, context, 2L, resultBytes, NULL, error);
        upload = arena.allocate(BYTES, 64);
        staging = arena.allocate(resultBytes, 64);
        argument = function("clSetKernelArg", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS);
        if (java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN) {
            tunnelFields = create("Kernel", createKernel, program, arena.allocateFrom("tunnelFields"), error);
            tunnelBlocks = create("Kernel", createKernel, program, arena.allocateFrom("tunnelBlocks"), error);
            MemorySegment fields = create("MemObject", buffer, context, 1L,
                    (doubles ? 6L * Double.BYTES : 4L * Float.BYTES) * points(TunnelProgram.REGION_CELLS), NULL, error);
            for (MemorySegment target : new MemorySegment[]{tunnelFields, tunnelBlocks}) {
                check(argument, target, 0, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, input));
                check(argument, target, 1, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, fields));
            }
            check(argument, tunnelBlocks, 2, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, output));
        }
        // A failed dispatch can leave an asynchronous upload in flight. Drain the
        // queue before releasing its buffers or the host memory in the arena.
        MethodHandle finish = function("clFinish", JAVA_INT, ADDRESS);
        releases.push(() -> call(finish, queue));
        size = arena.allocate(JAVA_LONG);
        parameters = arena.allocate(32, 32);
        for (MemorySegment target : new MemorySegment[]{kernel, banks}) {
            check(argument, target, 0, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, input));
            check(argument, target, 1, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, output));
        }
        if (!shoreline.equals(NULL)) {
            check(argument, channels, 0, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, input));
            check(argument, channels, 1, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, output));
            check(argument, shoreline, 0, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, output));
        }
        write = transfer("clEnqueueWriteBuffer");
        read = transfer("clEnqueueReadBuffer");
        dispatch = function("clEnqueueNDRangeKernel", JAVA_INT, ADDRESS, ADDRESS, JAVA_INT,
                ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS);
        return true;
    }

    /** Prefer a discrete device when both it and an integrated GPU are installed. */
    private MemorySegment device() {
        MemorySegment platforms = arena.allocate(ADDRESS, MAX_DEVICES);
        MemorySegment devices = arena.allocate(ADDRESS, MAX_DEVICES);
        MemorySegment count = arena.allocate(JAVA_INT);
        MemorySegment info = arena.allocate(1024, 8);
        MethodHandle platformsOf = function("clGetPlatformIDs", JAVA_INT, JAVA_INT, ADDRESS, ADDRESS);
        MethodHandle devicesOf = function("clGetDeviceIDs", JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT, ADDRESS, ADDRESS);
        MethodHandle query = function("clGetDeviceInfo", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS, ADDRESS);
        if ((int) call(platformsOf, MAX_DEVICES, platforms, count) != 0) {
            return NULL;
        }
        MemorySegment selected = NULL;
        int total = Math.min(count.get(JAVA_INT, 0), MAX_DEVICES);
        for (int p = 0; p < total; p++) {
            if ((int) call(devicesOf, platforms.getAtIndex(ADDRESS, p), GPU, MAX_DEVICES, devices, count) != 0) {
                continue;
            }
            for (int i = 0; i < Math.min(count.get(JAVA_INT, 0), MAX_DEVICES); i++) {
                MemorySegment candidate = devices.getAtIndex(ADDRESS, i);
                check(query, candidate, DEVICE_NAME, info.byteSize(), info, NULL);
                name = info.getString(0);
                selected = candidate;
                check(query, candidate, UNIFIED_MEMORY, 4L, info, NULL);
                if (info.get(JAVA_INT, 0) == 0) {
                    return selected;
                }
            }
        }
        return selected;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void route(DemGrid grid, float[] filled, long seed, int[] out) {
        long bytes = (long) filled.length * Float.BYTES;
        // The in-order queue completes the upload before dispatch. Only the final
        // read has to block the generation thread.
        upload.copyFrom(MemorySegment.ofArray(filled));
        check(write, queue, input, 0, 0L, bytes, upload, 0, NULL, NULL);
        gridArgument(kernel, 2, grid.originX(), grid.originZ(), grid.width(), grid.depth());
        parameters.set(JAVA_INT, 0, grid.cell());
        check(argument, kernel, 3, 4L, parameters);
        parameters.set(JAVA_LONG, 0, seed);
        check(argument, kernel, 4, 8L, parameters);
        run(kernel, MemorySegment.ofArray(out));
    }

    @Override
    public boolean survey(ShoreNoise.Parameters noise, int x, int z, int width, int step, float[] out) {
        if (shoreline.equals(NULL)) {
            return false;
        }
        gridArgument(shoreline, 1, x, z, width, step);
        parameters.set(JAVA_LONG, 0, noise.seed());
        check(argument, shoreline, 2, 8L, parameters);
        parameters.set(JAVA_DOUBLE, 0, noise.offsetX());
        parameters.set(JAVA_DOUBLE, 8, noise.offsetZ());
        parameters.set(JAVA_DOUBLE, 16, noise.frequency());
        parameters.set(JAVA_DOUBLE, 24, ShoreNoise.SCALE);
        check(argument, shoreline, 3, 32L, parameters);
        parameters.set(JAVA_FLOAT, 0, noise.roundness());
        check(argument, shoreline, 4, 4L, parameters);
        run(shoreline, MemorySegment.ofArray(out));
        return true;
    }

    @Override
    public boolean banks(float[] data, int samples, int runs, int shore, int[] result) {
        upload.copyFrom(MemorySegment.ofArray(data));
        check(write, queue, input, 0, 0L, (long) data.length * Float.BYTES, upload, 0, NULL, NULL);
        gridArgument(banks, 2, samples, runs, shore, 0);
        run(banks, MemorySegment.ofArray(result));
        return true;
    }

    @Override
    public boolean channels(int[] data, int x, int z, int width, int offset, int[] result) {
        if (channels.equals(NULL)) {
            return false;
        }
        upload.copyFrom(MemorySegment.ofArray(data));
        check(write, queue, input, 0, 0L, (long) data.length * Integer.BYTES, upload, 0, NULL, NULL);
        gridArgument(channels, 2, x, z, width, offset);
        run(channels, MemorySegment.ofArray(result));
        return true;
    }

    @Override
    public boolean supportsTunnels() {
        return tunnelBlocks != null;
    }

    private static int points(int side) {
        return (side + 1) * (side + 1) * (TunnelProgram.CELLS + 1);
    }

    @Override
    public boolean exactTunnels() {
        return exact;
    }

    @Override
    public boolean tunnels(TunnelProgram program, int x, int y, int z, TunnelProgram.Masks result) {
        if (exact != result.exact()) {
            throw new IllegalArgumentException("Tunnel kernel and mask format differ");
        }
        var p = program.parameters();
        MemorySegment config;
        if (exact) {
            config = MemorySegment.ofArray(p);
        } else {
            long[] axes = TunnelBounds.axes(p, x, y, z, result.side() + 1);
            if (axes == null) {
                return false;
            }
            config = MemorySegment.ofArray(axes);
        }
        upload.copyFrom(config);
        check(write, queue, input, 0, 0L, config.byteSize(), upload, 0, NULL, NULL);
        int side = result.side();
        gridArgument(tunnelFields, 2, x, y, z, side + 1);
        enqueue(tunnelFields, points(side));
        enqueue(tunnelBlocks, side * side * TunnelProgram.CELLS);
        download(MemorySegment.ofArray(result.words()));
        return true;
    }

    private void gridArgument(MemorySegment target, int index, int x, int z, int width, int last) {
        parameters.set(JAVA_INT, 0, x);
        parameters.set(JAVA_INT, 4, z);
        parameters.set(JAVA_INT, 8, width);
        parameters.set(JAVA_INT, 12, last);
        check(argument, target, index, 16L, parameters);
    }

    private void run(MemorySegment target, MemorySegment out) {
        enqueue(target, out.byteSize() / 4);
        download(out);
    }

    private void enqueue(MemorySegment target, long workItems) {
        size.set(JAVA_LONG, 0, workItems);
        check(dispatch, queue, target, 1, NULL, size, NULL, 0, NULL, NULL);
    }

    private void download(MemorySegment out) {
        long bytes = out.byteSize();
        check(read, queue, output, 1, 0L, bytes, staging, 0, NULL, NULL);
        out.copyFrom(staging.asSlice(0, bytes));
    }

    private MethodHandle transfer(String symbol) {
        return function(symbol, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG, ADDRESS, JAVA_INT, ADDRESS, ADDRESS);
    }

    private MethodHandle function(String symbol, MemoryLayout result, MemoryLayout... arguments) {
        return linker.downcallHandle(library.find(symbol).orElseThrow(), FunctionDescriptor.of(result, arguments));
    }

    private MemorySegment create(String kind, MethodHandle function, Object... args) {
        MethodHandle release = function("clRelease" + kind, JAVA_INT, ADDRESS);
        MemorySegment value = (MemorySegment) call(function, args);
        if (value.equals(NULL)) {
            throw new IllegalStateException("OpenCL " + kind + " error " + ((MemorySegment) args[args.length - 1]).get(JAVA_INT, 0));
        }
        releases.push(() -> call(release, value));
        return value;
    }

    private static void check(MethodHandle function, Object... args) {
        int code = (int) call(function, args);
        if (code != 0) {
            throw new IllegalStateException("OpenCL error " + code);
        }
    }

    private static Object call(MethodHandle function, Object... args) {
        try {
            return function.invokeWithArguments(args);
        } catch (Throwable failure) {
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(failure);
        }
    }

    @Override
    public void close() {
        while (!releases.isEmpty()) {
            releases.pop().run();
        }
        arena.close();
    }
}
