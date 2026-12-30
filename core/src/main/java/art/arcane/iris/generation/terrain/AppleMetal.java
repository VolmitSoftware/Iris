package art.arcane.iris.generation.terrain;

import art.arcane.volmlib.util.noise.CNG;
import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.hydrology.grid.GridCompute;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Concurrent JNI operations lease separate buffers. Each world owns its own generators. */
public final class AppleMetal {
    private static final int LEVELS = 97;
    private static final System.Logger LOG = System.getLogger(AppleMetal.class.getName());
    private static boolean loaded;
    private static boolean unavailable;
    private static int users;

    private static synchronized native String open(String source);
    private static synchronized native void sample(int width, int seed, int[] axes, float[] samples);
    private static synchronized native void project(int side, float[] input, long[] masks);
    private static synchronized native void scan(short[] palette, short[][] sections, int height, int[] result);
    private static synchronized native void volume(int words, float[] data, int[] result);
    private static synchronized native void openRivers(String source);
    private static final ReentrantReadWriteLock TRANSFER_GATE = new ReentrantReadWriteLock();
    private static final AtomicInteger RIVER_SLOTS = new AtomicInteger(0xff);
    private static native void survey(int slot, boolean halo, int width, int offset, float[] data, int[] result);
    private static synchronized native void openBiomes(String source);
    private static native void upscale(int slot, long seed, int[] cells, int count, byte[] choices);
    private static boolean biomesReady;
    private static synchronized native void close();
    // Large region dispatches must not serialize foreground surface and terrain queries.
    // Each stream has its own input, result and lattice buffers.
    private static final int TUNNEL_STREAMS = Runtime.getRuntime().availableProcessors() >= 8 ? 2 : 1;
    private static final AtomicInteger TUNNEL_SLOTS = new AtomicInteger((1 << TUNNEL_STREAMS) - 1);
    private static native void openTunnels(String source);
    private static native long[] carveBand(int slot, int cells, int[] axes, long[] words, int[] offsets, long[] retry);
    private static boolean tunnelsReady;
    private static boolean riversReady;
    private static String deviceName;

    static boolean supported() {
        return System.getProperty("os.name", "").startsWith("Mac")
                && "aarch64".equals(System.getProperty("os.arch"));
    }

    private static InputStream resource(String name) throws IOException {
        InputStream stream = AppleMetal.class.getResourceAsStream("/iris/terrain/" + name);
        if (stream == null) throw new IOException("Missing Metal resource " + name);
        return stream;
    }

    private static void load() throws IOException {
        // Each plugin class loader needs its own native image. macOS keeps the loaded image mapped.
        var path = Files.createTempFile("iris-metal-", ".dylib");
        try (var stream = resource("libIrisMetal.dylib")) {
            Files.copy(stream, path, StandardCopyOption.REPLACE_EXISTING);
            System.load(path.toAbsolutePath().toString());
            loaded = true;
        } finally {
            Files.deleteIfExists(path);
        }
    }

    static AppleMetal acquire(String key, double[] params, CNG[] noises) {
        AppleMetal program = new AppleMetal(key, params, noises);
        return retain() ? program : null;
    }

    /** A separate lease for pack-independent operations, even when no expression was specialized. */
    public static GridCompute.TerrainDevice openTerrain() {
        if (!supported() || Runtime.version().feature() < 25 || !GridCompute.enabled() || !retain()) return null;
        boolean tunnels = prepareTunnels();
        boolean rivers = prepareRivers();
        boolean biomes = rivers && prepareBiomes();
        return new GridCompute.TerrainDevice() {
            private volatile boolean closed;

            public boolean supportsRivers() { return rivers && RIVER_SLOTS.get() != 0; }

            public boolean rivers(boolean halo, int width, int offset, float[] data, int[] result) {
                if (!rivers || !TRANSFER_GATE.readLock().tryLock()) return false;
                try {
                    if (closed) return false;
                    int free = RIVER_SLOTS.getAndUpdate(bits -> bits & (bits - 1));
                    if (free == 0) return false;
                    int slot = Integer.numberOfTrailingZeros(free);
                    try {
                        survey(slot, halo, width, offset, data, result);
                        return true;
                    } finally {
                        RIVER_SLOTS.getAndUpdate(bits -> bits | (1 << slot));
                    }
                } finally {
                    TRANSFER_GATE.readLock().unlock();
                }
            }

            public boolean biomeCorners(long seed, int[] cells, int count, byte[] choices) {
                if (!biomes || !TRANSFER_GATE.readLock().tryLock()) return false;
                try {
                    if (closed) return false;
                    int free = RIVER_SLOTS.getAndUpdate(bits -> bits & (bits - 1));
                    if (free == 0) return false;
                    int slot = Integer.numberOfTrailingZeros(free);
                    try {
                        upscale(slot, seed, cells, count, choices);
                        return true;
                    } finally {
                        RIVER_SLOTS.getAndUpdate(bits -> bits | (1 << slot));
                    }
                } finally {
                    TRANSFER_GATE.readLock().unlock();
                }
            }

            public int tunnelStreams() { return TUNNEL_STREAMS; }
            public boolean supportsTunnels() { return tunnels; }
            public boolean exactTunnels() { return tunnels; }

            public boolean tunnels(TunnelProgram program, int x, int y, int z, TunnelProgram.Masks result) {
                return result.exact() && band(program, x, y, z, result.side(), result) != null;
            }

            public TunnelProgram.Masks compactTunnels(TunnelProgram program, int x, int y, int z, boolean region) {
                return band(program, x, y, z, region ? TunnelProgram.REGION_CELLS : TunnelProgram.CELLS, null);
            }

            private TunnelProgram.Masks band(TunnelProgram program, int x, int y, int z, int side, TunnelProgram.Masks result) {
                if (!tunnels) return null;
                int[] input = MetalTunnels.inputs(program, x, y, z, side);
                if (input == null) return null;
                if (!TRANSFER_GATE.readLock().tryLock()) return null;
                try {
                    if (closed) return null;
                    int free = TUNNEL_SLOTS.getAndUpdate(bits -> bits & (bits - 1));
                    if (free == 0) return null;
                    int slot = Integer.numberOfTrailingZeros(free);
                    try {
                        if (result != null) {
                            carveBand(slot, side, input, result.words(), null, null);
                            return result;
                        }
                        int groups = side * side * TunnelProgram.CELLS / Long.SIZE;
                        int[] offsets = new int[groups];
                        long[] retry = new long[groups];
                        long[] words = carveBand(slot, side, input, null, offsets, retry);
                        return TunnelProgram.Masks.packed(side, words, offsets, retry);
                    } finally {
                        TUNNEL_SLOTS.getAndUpdate(bits -> bits | (1 << slot));
                    }
                } finally {
                    TRANSFER_GATE.readLock().unlock();
                }
            }

            public String name() { return deviceName; }
            public String api() { return "Metal"; }

            public synchronized void surfaces(short[] codes, short[][] sections, int height, int[] result) {
                if (closed) throw new IllegalStateException("Closed Metal queue");
                scan(codes, sections, height, result);
            }

            public synchronized boolean project(double[] data, int length, int words, int[] result) {
                if (closed) return false;
                float[] packed = new float[length];
                for (int i = 0; i < length; i++) packed[i] = (float) data[i];
                volume(words, packed, result);
                return true;
            }

            public synchronized void close() {
                if (!closed) {
                    closed = true;
                    releaseDevice();
                }
            }
        };
    }

    private static synchronized boolean prepareBiomes() {
        if (biomesReady) return true;
        try (var source = resource("biomes.cl")) {
            openBiomes(new String(source.readAllBytes(), StandardCharsets.UTF_8));
            biomesReady = true;
            return true;
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Metal biome kernel unavailable (" + failure + ")");
            return false;
        }
    }

    private static synchronized boolean prepareRivers() {
        if (riversReady) return true;
        try (var source = resource("rivers.metal")) {
            openRivers(new String(source.readAllBytes(), StandardCharsets.UTF_8));
            if (!GridCompute.verifyRivers((halo, width, offset, data, result) -> {
                survey(0, halo, width, offset, data, result);
                return true;
            })) throw new IllegalStateException("Metal river projection mismatch");
            riversReady = true;
            LOG.log(System.Logger.Level.INFO, "Iris verified Metal river banks and channels");
            return true;
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Metal river kernels unavailable (" + failure + ")");
            return false;
        }
    }

    private static synchronized boolean prepareTunnels() {
        if (tunnelsReady) return true;
        try (var common = resource("end.metal"); var caves = resource("tunnels.metal")) {
            openTunnels(new String(common.readAllBytes(), StandardCharsets.UTF_8) + "\n"
                    + new String(caves.readAllBytes(), StandardCharsets.UTF_8));
            tunnelsReady = true;
            return true;
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Metal tunnel kernels unavailable (" + failure + ")");
            return false;
        }
    }

    private static synchronized boolean retain() {
        if (unavailable) return false;
        try {
            if (users == 0) {
                if (!loaded) load();
                try (var end = resource("end.metal"); var terrain = resource("terrain.metal")) {
                    deviceName = open(new String(end.readAllBytes(), StandardCharsets.UTF_8) + "\n"
                            + new String(terrain.readAllBytes(), StandardCharsets.UTF_8));
                    verify();
                    LOG.log(System.Logger.Level.INFO, "Iris verified Metal terrain on " + deviceName);
                }
            }
            users++;
            return true;
        } catch (IOException | RuntimeException | LinkageError failure) {
            unavailable = true;
            if (users == 0 && loaded) {
                try { close(); } catch (LinkageError ignored) { /* incompatible native image */ }
            }
            LOG.log(System.Logger.Level.WARNING, "Iris using CPU terrain (" + failure + ")");
            return false;
        }
    }

    void release() {
        releaseDevice();
    }

    private static synchronized void releaseDevice() {
        if (--users == 0) {
            tunnelsReady = false;
            riversReady = false;
            biomesReady = false;
            TRANSFER_GATE.writeLock().lock();
            try {
                close();
            } finally {
                TRANSFER_GATE.writeLock().unlock();
            }
        }
    }

    private final String key;
    private final double[] p;
    private final CNG[] noises;
    private final MetalGraph.Program program;
    private final CompiledFields reference;

    private AppleMetal(String key, double[] params, CNG[] noises) {
        this.key = key;
        this.p = params;
        this.noises = noises;
        this.program = MetalGraph.lookup(key);
        this.reference = CompiledFields.lookup(key);
    }

    static int split(int[] axes, int at, double x) {
        // Bound the integer portion so skew/unskew arithmetic fits in signed int32.
        if (!Double.isFinite(x) || Math.abs(x)>90_000_000)
            throw new IllegalArgumentException("Unsupported Metal coordinate");
        int i=(int)Math.floor(x);
        axes[at]=i;
        axes[at+1]=Float.floatToRawIntBits((float)(x-i));
        return at+2;
    }

    private int[] axes(int width,int u,int v) {
        double[][] transforms=program.transforms();
        int[] axes=new int[transforms.length*2*(2*width+LEVELS)];
        int at=0;
        for (double[] t : transforms) {
            // Match CNG scale -> OffsetNoiseGenerator -> FastNoiseDouble frequency.
            for(int i=0;i<width;i++)
                at=split(axes,at,(((u+i*4)/t[0]+t[1])*p[19]+p[20])*p[22]);
            for(int i=0;i<LEVELS;i++)
                at=split(axes,at,((i*4-128)*t[2]+t[3])*p[19]*p[22]);
            for(int i=0;i<width;i++)
                at=split(axes,at,(((v+i*4)/t[4]+t[5])*p[19]+p[21])*p[22]);
        }
        return axes;
    }

    void tile(int u,int v,int side,long[] words) {
        int width=side/4+1;
        int count=width*width*LEVELS;
        int channels=program.transforms().length;
        int[] data=axes(width,u,v);
        float[] noise=new float[channels*count];
        sample(width,(int)Double.doubleToRawLongBits(p[23]),data,noise);
        double[] graph=new double[count];
        float[] distance=new float[count];
        for(int iz=0;iz<width;iz++) {
            for(int ix=0;ix<width;ix++) {
                int x=u+ix*4, z=v+iz*4, at=(iz*width+ix)*LEVELS;
                program.graph().column(noises,x,z,noise,at,count,graph);
                for(int level=0;level<LEVELS;level++) {
                    int idx=at+level;
                    double d=graph[idx];
                    boolean tie=false;
                    for(int channel=0;channel<channels;channel++)
                        tie |= !Float.isFinite(noise[idx+channel*count]);
                    // Near zero the square root in cracks() amplifies a small FP32 error.
                    // Recompute those anchors plus any ambiguous lattice decisions.
                    if(tie || !Double.isFinite(d) || (level<=38 && Math.abs(128-level*4-d)<8.0)) {
                        d=reference.evaluate(noises,x,level*4,z);
                        if(!Double.isFinite(d)) throw new IllegalStateException("Invalid reference for "+key);
                    }
                    distance[idx]=(float)d;
                }
            }
        }
        project(side,distance,words);
    }

    private static void verify() {
        int width=2;
        int[] axes=new int[2*(width*2+LEVELS)];
        int at=0;
        for(double x:new double[]{1274044.135,1274045.292}) at=split(axes,at,x);
        for(int i=0;i<LEVELS;i++) at=split(axes,at,i*0.127-18.375);
        for(double z:new double[]{1721467.33,1721468.54}) at=split(axes,at,z);
        int seed=0xc376bf15;
        float[] values=new float[4*LEVELS];
        sample(width,seed,axes,values);
        var exact=new art.arcane.volmlib.util.noise.FastNoiseDouble((long)seed);
        exact.setFrequency(1.0);
        int verified=0;
        for(int i=0;i<values.length;i++) {
            if(!Float.isFinite(values[i])) continue;
            double raw=exact.GetSimplex((i/LEVELS)%2==0 ? 1274044.135 : 1274045.292,
                (i%LEVELS)*0.127-18.375, i/LEVELS<2 ? 1721467.33 : 1721468.54);
            if(Math.abs(0.5+0.5*raw-values[i])>0.00001) throw new IllegalStateException("Simplex mismatch at "+i);
            verified++;
        }
        if(verified<380) throw new IllegalStateException("Insufficient verified noise samples");
        float[] distances=new float[4*LEVELS];
        long[] words=new long[16*13];
        java.util.Arrays.fill(distances,12.0f);
        project(4,distances,words);
        for(int col=0;col<16;col++) {
            for(int y=0;y<=384;y++) {
                int a=y&-4,b=Math.min(a+4,384);
                double t=(y-a)*0.25;
                double land0=a==0 ? 0 : 128*EndTerrain.density(a,12);
                double land1=128*EndTerrain.density(b,12);
                double crack0=a==0 ? 0 : 32*EndTerrain.cracks(a,12);
                double crack1=32*EndTerrain.cracks(b,12);
                double ridge=Math.max(0,1-Math.abs(crack0+(crack1-crack0)*t)/32);
                double score=256.5-y+(land0+(land1-land0)*t)-Math.min(y*32,128)*ridge*ridge;
                long word=words[col*13+y/32];
                if((score>=0) != ((word & (1L<<(y&31)))!=0)) throw new IllegalStateException("Mask mismatch at "+y);
            }
        }
    }
}
