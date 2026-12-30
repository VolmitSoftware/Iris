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
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.Locale;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/** OpenCL 1.2 through the system driver. Each buffer belongs to one in-order queue. */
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
    private final ConcurrentLinkedDeque<Runnable> releases = new ConcurrentLinkedDeque<>();
    private final Linker linker = Linker.nativeLinker();
    private SymbolLookup library;
    private String name;
    private MemorySegment context;
    private MemorySegment queue;
    private MemorySegment terrainScratch;
    private final java.util.Map<String, java.util.concurrent.CompletableFuture<MemorySegment>> terrainKernels =
            new java.util.HashMap<>();
    private final java.util.concurrent.ExecutorService compiler = java.util.concurrent.Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("Iris terrain compiler").factory());
    private MemorySegment kernel;
    private MemorySegment shoreline;
    private MemorySegment banks;
    private MemorySegment channels;
    private MemorySegment surfaces;
    private boolean exact;
    private TunnelQueue tunnels;
    // Only the tunnel thread uses these transfer buffers. A device limited to tunnel
    // bounds can still supply full masks for rooms.
    private final TunnelProgram.Masks[] masks = new TunnelProgram.Masks[4];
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
        context = create("Context", function("clCreateContext", ADDRESS,
                ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS), NULL, 1, arena.allocateFrom(ADDRESS, device), NULL, NULL, error);
        queue = create("CommandQueue", function("clCreateCommandQueue", ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS),
                context, device, 0L, error);
        // Apple's OpenCL compiler defines cl_khr_fp64 even on GPUs without doubles.
        // Ask the selected device before sending it any double-precision code.
        MemorySegment fp = arena.allocate(JAVA_LONG);
        MethodHandle query = function("clGetDeviceInfo", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS, ADDRESS);
        boolean doubles = (int) call(query, device, DOUBLE_FP_CONFIG, fp.byteSize(), fp, NULL) == 0 && fp.get(JAVA_LONG, 0) != 0;
        exact = doubles;
        MemorySegment source = arena.allocateFrom(DRAINAGE + BankKernel.SOURCE + SurfaceKernel.SOURCE + (doubles ? SHORELINE + ChannelKernel.SOURCE + TunnelKernels.SOURCE : TunnelBounds.SOURCE));
        MemorySegment program = create("Program", function("clCreateProgramWithSource", ADDRESS,
                ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS), context, 1, arena.allocateFrom(ADDRESS, source), NULL, error);
        check(function("clBuildProgram", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                program, 0, NULL, NULL, NULL, NULL);
        MethodHandle createKernel = function("clCreateKernel", ADDRESS, ADDRESS, ADDRESS, ADDRESS);
        kernel = create("Kernel", createKernel, program, arena.allocateFrom("drainage"), error);
        banks = create("Kernel", createKernel, program, arena.allocateFrom("riverBanks"), error);
        surfaces = create("Kernel", createKernel, program, arena.allocateFrom("surfaces"), error);
        channels = doubles ? create("Kernel", createKernel, program, arena.allocateFrom("channels"), error) : NULL;
        shoreline = doubles ? create("Kernel", createKernel, program, arena.allocateFrom("shoreline"), error) : NULL;
        MethodHandle buffer = function("clCreateBuffer", ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG, ADDRESS, ADDRESS);
        input = create("MemObject", buffer, context, 4L, BYTES, NULL, error);
        long resultBytes = Math.max(BYTES, (long) TunnelProgram.Masks.wordsFor(TunnelProgram.REGION_CELLS) * Long.BYTES);
        output = create("MemObject", buffer, context, 2L, resultBytes, NULL, error);
        upload = arena.allocate(BYTES, 64);
        staging = arena.allocate(resultBytes, 64);
        argument = function("clSetKernelArg", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, ADDRESS);
        if (java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN) {
            tunnels = new TunnelQueue(device, program, buffer, createKernel, error, resultBytes);
        }
        // A failed dispatch can leave an asynchronous upload in flight. Drain the
        // queue before releasing its buffers or the host memory in the arena.
        MethodHandle finish = function("clFinish", JAVA_INT, ADDRESS);
        releases.push(() -> call(finish, queue));
        size = arena.allocate(JAVA_LONG);
        parameters = arena.allocate(32, 32);
        for (MemorySegment target : new MemorySegment[]{kernel, banks, surfaces}) {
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
        if (!os.startsWith("mac")) prepareRivers(device);
        return true;
    }

    // A synchronous, large tunnel download must not exclude every hydrology
    // worker. Each survey has its own in-order queue and immutable buffer bindings.
    private boolean densityReady;
    private boolean biomesReady;
    private final ConcurrentLinkedDeque<RiverQueue> riverQueues = new ConcurrentLinkedDeque<>();
    private final ReentrantReadWriteLock riverLock = new ReentrantReadWriteLock();

    private void prepareRivers(MemorySegment device) {
        try (var stream = OpenClGrid.class.getResourceAsStream("/iris/terrain/rivers.cl")) {
            if (stream == null) return;
            MemorySegment error = arena.allocate(JAVA_INT);
            MemorySegment source = arena.allocateFrom(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            MemorySegment program = create("Program", function("clCreateProgramWithSource", ADDRESS,
                    ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS), context, 1, arena.allocateFrom(ADDRESS, source), NULL, error);
            check(function("clBuildProgram", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    program, 0, NULL, NULL, NULL, NULL);
            MemorySegment noise = exact ? densityProgram(error) : NULL;
            MemorySegment upscale = biomeProgram(error);
            RiverQueue first = new RiverQueue(device, program, noise, upscale, error);
            if (!GridCompute.verifyRivers(first)) throw new IllegalStateException("OpenCL river projection mismatch");
            riverQueues.add(first);
            densityReady = !noise.equals(NULL);
            biomesReady = !upscale.equals(NULL);
            // Density, biome and channel batches share these queues. A worker uses the CPU when all are busy.
            int lanes = Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 4, 8);
            for (int i = 1; i < lanes; i++) {
                riverQueues.add(new RiverQueue(device, program, noise, upscale, error));
            }
            System.getLogger(OpenClGrid.class.getName()).log(System.Logger.Level.INFO, "Iris verified OpenCL river banks and channels");
        } catch (java.io.IOException | RuntimeException | LinkageError e) {
            System.getLogger(OpenClGrid.class.getName()).log(System.Logger.Level.WARNING, "OpenCL river kernels unavailable (" + e + ")");
        }
    }

    private MemorySegment biomeProgram(MemorySegment error) {
        try (var stream = OpenClGrid.class.getResourceAsStream("/iris/terrain/biomes.cl")) {
            if (stream == null) return NULL;
            MemorySegment source = arena.allocateFrom(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            MemorySegment program = create("Program", function("clCreateProgramWithSource", ADDRESS,
                    ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS), context, 1, arena.allocateFrom(ADDRESS, source), NULL, error);
            check(function("clBuildProgram", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    program, 0, NULL, NULL, NULL, NULL);
            return program;
        } catch (java.io.IOException | RuntimeException | LinkageError e) {
            System.getLogger(OpenClGrid.class.getName()).log(System.Logger.Level.WARNING, "OpenCL biome selection unavailable (" + e + ")");
            return NULL;
        }
    }

    @Override
    public boolean biomeCorners(long seed, int[] cells, int count, byte[] choices) {
        if (!biomesReady || !riverLock.readLock().tryLock()) return false;
        try {
            RiverQueue slot = riverQueues.poll();
            if (slot == null) return false;
            slot.biomes(seed, cells, count, choices);
            riverQueues.offer(slot);
            return true;
        } finally {
            riverLock.readLock().unlock();
        }
    }

    private MemorySegment densityProgram(MemorySegment error) {
        try (var stream = OpenClGrid.class.getResourceAsStream("/iris/terrain/density.cl")) {
            if (stream == null) return NULL;
            MemorySegment source = arena.allocateFrom("#pragma OPENCL FP_CONTRACT OFF\n" + SHORELINE + TunnelKernels.SIMPLEX
                    + new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            MemorySegment program = create("Program", function("clCreateProgramWithSource", ADDRESS,
                    ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS), context, 1, arena.allocateFrom(ADDRESS, source), NULL, error);
            check(function("clBuildProgram", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    program, 0, NULL, NULL, NULL, NULL);
            return program;
        } catch (java.io.IOException | RuntimeException | LinkageError e) {
            System.getLogger(OpenClGrid.class.getName()).log(System.Logger.Level.WARNING, "OpenCL cave noise unavailable (" + e + ")");
            return NULL;
        }
    }

    @Override
    public boolean supportsDensity() {
        return densityReady && !riverQueues.isEmpty();
    }

    @Override
    public boolean density(long[] graph, double[] x, double[] y, double[] z, int count, double[] result) {
        if (!densityReady || !riverLock.readLock().tryLock()) return false;
        try {
            RiverQueue slot = riverQueues.poll();
            if (slot == null) return false;
            slot.density(graph, x, y, z, count, result);
            riverQueues.offer(slot);
            return true;
        } finally {
            riverLock.readLock().unlock();
        }
    }

    @Override
    public boolean supportsRivers() {
        return !riverQueues.isEmpty();
    }

    @Override
    public boolean rivers(boolean halo, int width, int offset, float[] data, int[] result) {
        if (!riverLock.readLock().tryLock()) return false;
        try {
            RiverQueue slot = riverQueues.poll();
            if (slot == null) return false;
            // A failed transfer may still own its buffers. Retire that slot.
            slot.rivers(halo, width, offset, data, result);
            riverQueues.offer(slot);
            return true;
        } finally {
            riverLock.readLock().unlock();
        }
    }

    private final class RiverQueue implements GridCompute.RiverProjector {
        private final MemorySegment commands, source, target, bank, channel, density, biome;
        private final MemorySegment cellSize = arena.allocateFrom(JAVA_LONG, 64L);
        private final MemorySegment send = arena.allocate(BYTES, 64);
        private final MemorySegment receive = arena.allocate(BYTES, 64);
        private final MemorySegment dimensions = arena.allocate(8, 8);

        RiverQueue(MemorySegment device, MemorySegment program, MemorySegment noise, MemorySegment upscale, MemorySegment error) {
            commands = create("CommandQueue", function("clCreateCommandQueue", ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS),
                    context, device, 0L, error);
            MethodHandle buffer = function("clCreateBuffer", ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG, ADDRESS, ADDRESS);
            source = create("MemObject", buffer, context, 4L, BYTES, NULL, error);
            target = create("MemObject", buffer, context, 2L, BYTES, NULL, error);
            MethodHandle factory = function("clCreateKernel", ADDRESS, ADDRESS, ADDRESS, ADDRESS);
            bank = create("Kernel", factory, program, arena.allocateFrom("irisBanks"), error);
            channel = create("Kernel", factory, program, arena.allocateFrom("irisChannels"), error);
            density = noise.equals(NULL) ? NULL : create("Kernel", factory, noise, arena.allocateFrom("irisDensity"), error);
            biome = upscale.equals(NULL) ? NULL : create("Kernel", factory, upscale, arena.allocateFrom("irisBiomes"), error);
            for (MemorySegment operation : new MemorySegment[]{bank, channel, density, biome}) {
                if (operation.equals(NULL)) continue;
                check(argument, operation, 0, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, source));
                check(argument, operation, 1, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, target));
            }
            MethodHandle finish = function("clFinish", JAVA_INT, ADDRESS);
            releases.push(() -> call(finish, commands));
        }

        void biomes(long seed, int[] cells, int count, byte[] choices) {
            int bytes = count * 64;
            MemorySegment.copy(cells, 0, send, JAVA_INT, 0, count * 3);
            execute(biome, (int) seed, (int) (seed >>> 32), count * 12L, bytes, bytes);
            MemorySegment.copy(receive, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, choices, 0, bytes);
        }

        void density(long[] graph, double[] x, double[] y, double[] z, int count, double[] out) {
            int header = graph.length * Long.BYTES;
            int bytes = count * Double.BYTES;
            send.copyFrom(MemorySegment.ofArray(graph));
            MemorySegment.copy(x, 0, send, JAVA_DOUBLE, header, count);
            MemorySegment.copy(y, 0, send, JAVA_DOUBLE, header + bytes, count);
            MemorySegment.copy(z, 0, send, JAVA_DOUBLE, header + 2L * bytes, count);
            execute(density, graph.length / 8, count, header + 3L * bytes, count, bytes);
            MemorySegment.copy(receive, JAVA_DOUBLE, 0, out, 0, count);
        }

        @Override
        public boolean rivers(boolean halo, int width, int offset, float[] data, int[] result) {
            send.copyFrom(MemorySegment.ofArray(data));
            long bytes = (long) result.length * Integer.BYTES;
            execute(halo ? channel : bank, width, offset, (long) data.length * Float.BYTES,
                    halo ? result.length / GridCompute.CHANNEL_WORDS : result.length, bytes);
            MemorySegment.ofArray(result).copyFrom(receive.asSlice(0, bytes));
            return true;
        }

        private void execute(MemorySegment kernel, int width, int offset, long uploadBytes, int items, long bytes) {
            dimensions.set(JAVA_INT, 0, width);
            dimensions.set(JAVA_INT, 4, offset);
            check(argument, kernel, 2, 8L, dimensions);
            check(write, commands, source, 0, 0L, uploadBytes, send, 0, NULL, NULL);
            dimensions.set(JAVA_LONG, 0, items);
            check(dispatch, commands, kernel, 1, NULL, dimensions, kernel == biome ? cellSize : NULL, 0, NULL, NULL);
            check(read, commands, target, 1, 0L, bytes, receive, 0, NULL, NULL);
        }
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
    public void surfaces(short[] palette, short[][] sections, int height, int[] masks) {
        MemorySegment codes = MemorySegment.ofArray(palette);
        long bytes = codes.byteSize() + (long) sections.length * 8192;
        if (bytes > BYTES || masks.length != sections.length * 256) {
            throw new IllegalArgumentException("Invalid surface batch");
        }
        upload.copyFrom(codes);
        long at = codes.byteSize();
        for (short[] section : sections) {
            MemorySegment range = upload.asSlice(at, 8192);
            if (section == null) range.fill((byte) 0);
            else range.copyFrom(MemorySegment.ofArray(section));
            at += 8192;
        }
        check(write, queue, input, 0, 0L, bytes, upload, 0, NULL, NULL);
        gridArgument(surfaces, 2, palette.length, height, 0, 0);
        run(surfaces, MemorySegment.ofArray(masks));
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
        return tunnels != null;
    }

    private static int points(int side) {
        return (side + 1) * (side + 1) * (TunnelProgram.CELLS + 1);
    }

    @Override
    public boolean exactTunnels() {
        return exact;
    }

    @Override
    public TunnelProgram.Masks compactTunnels(TunnelProgram program, int x, int y, int z, boolean region) {
        boolean full = exact || program.room();
        int slot = (region ? 2 : 0) + (full ? 1 : 0);
        if (masks[slot] == null) {
            masks[slot] = new TunnelProgram.Masks(region, full);
        }
        return tunnels(program, x, y, z, masks[slot]) ? masks[slot].compact() : null;
    }

    @Override
    public boolean tunnels(TunnelProgram program, int x, int y, int z, TunnelProgram.Masks result) {
        if ((exact || program.room()) != result.exact()) {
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
        tunnels.run(config, x, y, z, result);
        return true;
    }

    /** The in-order queue for cave masks. It shares no kernel, buffer or host memory with the terrain queue. */
    private final class TunnelQueue {
        private final MemorySegment commands, source, target, fields, blocks;
        private final MemorySegment send = arena.allocate(BYTES, 64);
        private final MemorySegment receive;
        private final MemorySegment dimensions = arena.allocate(JAVA_LONG);
        private final MemorySegment grid = arena.allocate(16, 16);

        TunnelQueue(MemorySegment device, MemorySegment program, MethodHandle buffer, MethodHandle factory,
                    MemorySegment error, long resultBytes) {
            commands = create("CommandQueue", function("clCreateCommandQueue", ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS),
                    context, device, 0L, error);
            source = create("MemObject", buffer, context, 4L, BYTES, NULL, error);
            target = create("MemObject", buffer, context, 2L, resultBytes, NULL, error);
            receive = arena.allocate(resultBytes, 64);
            fields = create("Kernel", factory, program, arena.allocateFrom("tunnelFields"), error);
            blocks = create("Kernel", factory, program, arena.allocateFrom("tunnelBlocks"), error);
            MemorySegment pointsBuffer = create("MemObject", buffer, context, 1L,
                    (exact ? 6L * Double.BYTES : 4L * Float.BYTES) * points(TunnelProgram.REGION_CELLS), NULL, error);
            for (MemorySegment operation : new MemorySegment[]{fields, blocks}) {
                check(argument, operation, 0, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, source));
                check(argument, operation, 1, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, pointsBuffer));
            }
            check(argument, blocks, 2, ADDRESS.byteSize(), arena.allocateFrom(ADDRESS, target));
            MethodHandle finish = function("clFinish", JAVA_INT, ADDRESS);
            releases.push(() -> call(finish, commands));
        }

        void run(MemorySegment config, int x, int y, int z, TunnelProgram.Masks result) {
            send.copyFrom(config);
            check(write, commands, source, 0, 0L, config.byteSize(), send, 0, NULL, NULL);
            int side = result.side();
            grid.set(JAVA_INT, 0, x);
            grid.set(JAVA_INT, 4, y);
            grid.set(JAVA_INT, 8, z);
            grid.set(JAVA_INT, 12, side + 1);
            check(argument, fields, 2, 16L, grid);
            dimensions.set(JAVA_LONG, 0, points(side));
            check(dispatch, commands, fields, 1, NULL, dimensions, NULL, 0, NULL, NULL);
            dimensions.set(JAVA_LONG, 0, (long) side * side * TunnelProgram.CELLS);
            check(dispatch, commands, blocks, 1, NULL, dimensions, NULL, 0, NULL, NULL);
            MemorySegment out = MemorySegment.ofArray(result.words());
            check(read, commands, target, 1, 0L, out.byteSize(), receive, 0, NULL, NULL);
            out.copyFrom(receive.asSlice(0, out.byteSize()));
        }
    }

    @Override
    public boolean supportsTerrain() {
        return exact;
    }

    // Driver compilation can take seconds on a cold cache. Continue with compiled CPU expressions
    // until the kernels are ready. Native handles can be registered by both the compiler and the queue.
    private MemorySegment ready(String key) {
        return terrainKernels.computeIfAbsent(key, k ->
                java.util.concurrent.CompletableFuture.supplyAsync(() -> compileTerrain(k), compiler)).getNow(null);
    }

    private synchronized MemorySegment compileTerrain(String key) {
        if (!arena.scope().isAlive()) throw new IllegalStateException("Closed OpenCL queue");
        boolean columns = key.equals("columns");
        boolean volume = key.equals("volume");
        String text;
        try (var stream = OpenClGrid.class.getResourceAsStream("/iris/terrain/" + key + ".cl")) {
            if (stream == null) throw new IllegalStateException("Missing terrain kernel " + key);
            text = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        try (Arena tmp = Arena.ofConfined()) {
            MemorySegment error = tmp.allocate(JAVA_INT);
            MemorySegment source = tmp.allocateFrom(columns || volume ? text :
                    "#pragma OPENCL FP_CONTRACT OFF\n" + SHORELINE + TunnelKernels.SIMPLEX + text);
            MemorySegment program = create("Program", function("clCreateProgramWithSource", ADDRESS,
                    ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS), context, 1, tmp.allocateFrom(ADDRESS, source), NULL, error);
            check(function("clBuildProgram", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    program, 0, NULL, NULL, NULL, NULL);
            MemorySegment target = create("Kernel", function("clCreateKernel", ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    program, tmp.allocateFrom(volume ? "volume" : columns ? "occupancy" : "terrain"), error);
            check(argument, target, 0, ADDRESS.byteSize(), tmp.allocateFrom(ADDRESS, columns ? terrainScratch : input));
            check(argument, target, 1, ADDRESS.byteSize(), tmp.allocateFrom(ADDRESS, columns || volume ? output : terrainScratch));
            return target;
        }
    }

    @Override
    public boolean project(double[] data, int length, int words, int[] result) {
        if (!exact) return false;
        MemorySegment projection = ready("volume");
        if (projection == null) return false;
        long bytes = (long) length * Double.BYTES;
        upload.copyFrom(MemorySegment.ofArray(data).asSlice(0, bytes));
        check(write, queue, input, 0, 0L, bytes, upload, 0, NULL, NULL);
        gridArgument(projection, 2, words, length, result.length / 2, 0);
        enqueue(projection, result.length / 2);
        download(MemorySegment.ofArray(result));
        return true;
    }

    @Override
    public boolean terrain(String key, double[] params, int x, int z, int side, long[] result) {
        if (!exact || side != 32 || result.length != side * side * 13 || params.length != 32
                || !key.startsWith("end/") || key.equals("end/volume") || key.equals("end/columns") || key.indexOf('/', 4) >= 0 || key.contains("..") || key.contains("\\")) {
            return false;
        }
        int width = side / 4 + 1;
        if (terrainScratch == null) {
            terrainScratch = create("MemObject", function("clCreateBuffer", ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG, ADDRESS, ADDRESS),
                    context, 1L, (long) width * width * 97 * Double.BYTES, NULL, arena.allocate(JAVA_INT));
        }
        MemorySegment columns = ready("columns");
        MemorySegment anchors = ready(key.substring(4));
        if (anchors == null || columns == null) return false;
        MemorySegment config = MemorySegment.ofArray(params);
        upload.copyFrom(config);
        check(write, queue, input, 0, 0L, config.byteSize(), upload, 0, NULL, NULL);
        gridArgument(anchors, 2, x, z, width, 97);
        enqueue(anchors, 97 * width * width);
        gridArgument(columns, 2, x, z, side, 0);
        enqueue(columns, result.length);
        download(MemorySegment.ofArray(result));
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
    public synchronized void close() {
        compiler.shutdownNow();
        riverLock.writeLock().lock();
        try {
            riverQueues.clear();
            while (!releases.isEmpty()) releases.pop().run();
            arena.close();
        } finally {
            riverLock.writeLock().unlock();
        }
    }
}
