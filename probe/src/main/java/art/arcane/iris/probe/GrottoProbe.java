package art.arcane.iris.probe;

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.hydrology.engine.HydrologyBinding;
import art.arcane.iris.generation.hydrology.engine.IrisHydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.underground.Grotto;
import art.arcane.iris.generation.hydrology.underground.GrottoShape;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class GrottoProbe {
    private static final String LOG = "[grotto-probe]";
    private static final int BELOW = 26;
    private static final int MARGIN = 12;
    private static final int SECTION_SCALE = 5;
    static final int SECTION_HALF = 28;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final long TRACE_CHUNK = System.getenv("GROTTO_TRACE") == null ? Long.MIN_VALUE : Long.parseLong(System.getenv("GROTTO_TRACE"));
    private static final List<List<String>> TRACE = Collections.synchronizedList(new ArrayList<>());
    private static final int HASH_RING = 3;
    private static final int TOUCH_RING = 1;

    private GrottoProbe() {
    }

    public static void main(String[] arguments) {
        int code = 2;
        try {
            String mode = arguments[0];
            HydrologyWindows.Target target = HydrologyWindows.Target.parse(arguments[1], arguments[2], arguments[3], arguments[4], "false");
            File out = new File(arguments[5]);
            out.mkdirs();
            int threads = arguments.length > 6 ? Integer.parseInt(arguments[6]) : 6;
            long failures = switch (mode) {
                case "plan" -> plan(target, out);
                case "blocks" -> blocks(target, out, threads, Integer.MAX_VALUE, Integer.MAX_VALUE, arguments.length > 7 ? Integer.parseInt(arguments[7]) : 0);
                case "hash" -> hashes(target, out, threads, arguments.length > 7 ? new File(arguments[7]) : null);
                case "site" -> blocks(target, out, threads, Integer.parseInt(arguments[7]), Integer.parseInt(arguments[8]), 1);
                default -> throw new IllegalArgumentException("Unknown mode " + mode);
            };
            System.out.println(LOG + " failures=" + failures);
            code = failures == 0L ? 0 : 1;
        } catch (Throwable failure) {
            failure.printStackTrace(System.out);
        }
        System.exit(code);
    }

    private static HydrologySettings settings(Engine engine) {
        IrisDimension dimension = engine.getDimension();
        return HydrologySettings.compile(dimension.getHydrology(), engine.getSeedManager().getBodies(), dimension.getFluidHeight(), 0, engine.getHeight());
    }

    private static HydrologyPlanHarness.Plans plans(Engine engine, HydrologySettings settings, HydrologyWindows.WindowRange range) {
        IrisHydrologyTerrainSource terrain = new IrisHydrologyTerrainSource(engine.getComplex(), engine.getDimension(), settings, MultiBurst.hydrology,
                MultiBurst.hydrology.parallelism(), HydrologyBinding.UNBOUND);
        return new HydrologyPlanHarness.Plans(settings, terrain, terrain::naturalSurface, range);
    }

    private static List<Grotto> grottos(HydrologyPlanHarness.Plans plans, HydrologyWindows.WindowRange windows) {
        List<Grotto> grottos = new ArrayList<>();
        for (Map.Entry<WindowKey, WindowPlan> entry : plans.windowPlans().entrySet()) {
            if (windows.contains(entry.getKey())) {
                grottos.addAll(entry.getValue().grottos());
            }
        }
        grottos.sort(Comparator.comparingLong(Grotto::id));
        return grottos;
    }

    private static double length(Grotto grotto) {
        double total = 0D;
        for (int point = grotto.coast() + 1; point < grotto.xs().length; point++) {
            total += Math.hypot(grotto.xs()[point] - grotto.xs()[point - 1], grotto.zs()[point] - grotto.zs()[point - 1]);
        }
        return total;
    }

    private static double sinuosity(Grotto grotto) {
        int last = grotto.xs().length - 1;
        return length(grotto) / Math.max(1D, Math.hypot(grotto.xs()[last] - grotto.xs()[grotto.coast()], grotto.zs()[last] - grotto.zs()[grotto.coast()]));
    }

    private static long plan(HydrologyWindows.Target target, File out) throws Exception {
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(target.pack(), target.dimension(), LOG);
             RealPackProbeSupport.EngineSession session = workspace.openEngine(target.seed(), false, "plan");
             PrintWriter writer = new PrintWriter(new File(out, "plan-" + target.seed() + ".tsv"))) {
            Engine engine = session.engine();
            HydrologySettings settings = settings(engine);
            HydrologyPlanHarness.Plans plans = plans(engine, settings, target.windows().grown(1));
            List<Grotto> grottos = grottos(plans, target.windows());
            writer.println("seed\tid\tmouthX\tmouthZ\tstations\tlength\tsinuosity\tmaxWidth\tmaxRoof\tholes\tlift");
            for (Grotto grotto : grottos) {
                writer.printf(Locale.ROOT, "%d\t%d\t%d\t%d\t%d\t%.0f\t%.2f\t%.1f\t%.1f\t%d\t%.1f%n", target.seed(), grotto.id(), grotto.mouthX(), grotto.mouthZ(), grotto.xs().length, length(grotto),
                        sinuosity(grotto), max(grotto.halfWidth()), max(grotto.roof()), grotto.holeX().length, max(grotto.lift()));
            }
            System.out.println(LOG + " seed " + target.seed() + " grottos " + grottos.size() + " failures " + plans.failures());
            return plans.failures().size();
        }
    }

    private static float max(float[] values) {
        float max = 0f;
        for (float value : values) {
            max = Math.max(max, value);
        }
        return max;
    }

    private static long blocks(HydrologyWindows.Target target, File out, int threads, int siteX, int siteZ, int images) throws Exception {
        long failures = 0L;
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(target.pack(), target.dimension(), LOG)) {
            long seed = target.seed();
            List<Grotto> grottos;
            List<Long> order;
            Map<Long, Long> forward = new ConcurrentHashMap<>();
            try (RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "blocks")) {
                Engine engine = session.engine();
                HydrologySettings settings = settings(engine);
                HydrologyPlanHarness.Plans plans = plans(engine, settings, target.windows().grown(1));
                failures += plans.failures().size();
                grottos = new ArrayList<>(grottos(plans, target.windows()));
                if (siteX != Integer.MAX_VALUE) {
                    grottos.sort(Comparator.comparingDouble((Grotto grotto) -> Math.hypot(grotto.mouthX() - siteX, grotto.mouthZ() - siteZ)));
                    for (Grotto grotto : grottos.subList(0, Math.min(5, grottos.size()))) {
                        System.out.printf(Locale.ROOT, "%s near site: mouth %d,%d off %.0f length %.0f sinuosity %.2f%n", LOG, grotto.mouthX(), grotto.mouthZ(),
                                Math.hypot(grotto.mouthX() - siteX, grotto.mouthZ() - siteZ), length(grotto), sinuosity(grotto));
                    }
                    grottos = new ArrayList<>(grottos.subList(0, Math.min(images, grottos.size())));
                }
                List<Reach> arms = new ArrayList<>();
                for (WindowPlan plan : plans.windowPlans().values()) {
                    for (Reach reach : plan.reaches()) {
                        if (reach.style()[0] == ReachStyle.TIDAL) {
                            arms.add(reach);
                        }
                    }
                }
                Set<Long> chunks = new TreeSet<>();
                for (Grotto grotto : grottos) {
                    int[] bounds = grotto.bounds();
                    for (int chunkZ = (bounds[1] - MARGIN) >> 4; chunkZ <= (bounds[3] + MARGIN) >> 4; chunkZ++) {
                        for (int chunkX = (bounds[0] - MARGIN) >> 4; chunkX <= (bounds[2] + MARGIN) >> 4; chunkX++) {
                            chunks.add(GrottoVolume.key(chunkX, chunkZ));
                        }
                    }
                }
                order = new ArrayList<>(chunks);
                int sea = settings.seaLevel();
                GrottoVolume volume = new GrottoVolume(sea - BELOW);
                generate(engine, order, threads, volume, forward);
                List<Stats> stats = new ArrayList<>();
                try (PrintWriter writer = new PrintWriter(new File(out, "blocks-" + seed + ".tsv"))) {
                    writer.println("seed\tid\tmouthX\tmouthZ\tlength\tsinuosity\twet\tdry\tleaks\tflowed\tcutOff\tmismatch\twetInRiver\tstrayWater\twallRun4\tflatRoof\tflatRoofAlong\tmultiSpan\toverhang\tmouthOpen\tskyOpen");
                    for (Grotto grotto : grottos) {
                        Stats stat = stats(engine, grotto, volume, sea);
                        stats.add(stat);
                        writer.printf(Locale.ROOT, "%d\t%d\t%d\t%d\t%.0f\t%.2f\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%.3f\t%.3f\t%.1f\t%.3f\t%.3f\t%d\t%.3f%n", seed, grotto.id(), grotto.mouthX(), grotto.mouthZ(), length(grotto), sinuosity(grotto),
                                stat.wet, stat.dry, stat.leaks, stat.flowed, stat.cutOff, stat.mismatch, stat.wetInRiver, stat.strayWater, stat.wallRun, stat.flatRoof, stat.flatRoofAlong, stat.multiSpan, stat.overhang, stat.mouthOpen, stat.skyOpen);
                        failures += stat.leaks + stat.flowed + stat.cutOff + stat.wetInRiver + stat.strayWater;
                    }
                }
                long joined = joined(grottos);
                long armBreach = armBreach(grottos, arms);
                failures += joined;
                System.out.println(LOG + " seed " + seed + " grottos " + grottos.size() + " chunks " + order.size() + " joined " + joined + " nearArm " + armBreach
                        + " leaks " + stats.stream().mapToLong(stat -> stat.leaks).sum() + " flowed " + stats.stream().mapToLong(stat -> stat.flowed).sum()
                        + " cutOff " + stats.stream().mapToLong(stat -> stat.cutOff).sum() + " mismatch " + stats.stream().mapToLong(stat -> stat.mismatch).sum()
                        + " wetInRiver " + stats.stream().mapToLong(stat -> stat.wetInRiver).sum() + " stray " + stats.stream().mapToLong(stat -> stat.strayWater).sum());
                int rendered = 0;
                for (Grotto grotto : grottos) {
                    if (rendered++ >= images) {
                        break;
                    }
                    GrottoRenders.render(grotto, volume, sea, new File(out, "grotto-" + seed + "-" + grotto.mouthX() + "_" + grotto.mouthZ() + ".png"));
                }
                List<Throwable> reports = RealPackProbeSupport.settleAndDrain(engine);
                if (!reports.isEmpty()) {
                    RealPackProbeSupport.printReports(LOG, "blocks", reports);
                    failures += reports.size();
                }
            }
            if (!order.isEmpty()) {
                List<Long> reversed = new ArrayList<>(order);
                Collections.reverse(reversed);
                Map<Long, Long> backward = new ConcurrentHashMap<>();
                try (RealPackProbeSupport.EngineSession second = workspace.openEngine(seed, false, "blocks-reverse")) {
                    generate(second.engine(), reversed, Math.max(1, threads / 2), new GrottoVolume(0), backward);
                }
                long mismatches = 0L;
                for (Map.Entry<Long, Long> entry : forward.entrySet()) {
                    if (!entry.getValue().equals(backward.get(entry.getKey()))) {
                        mismatches++;
                        int chunkX = (int) (entry.getKey() >> 32);
                        int chunkZ = (int) (long) entry.getKey();
                        boolean inside = false;
                        for (Grotto grotto : grottos) {
                            inside |= grotto.touches(chunkX << 4, chunkZ << 4, (chunkX << 4) + 15, (chunkZ << 4) + 15);
                        }
                        System.out.println(LOG + " seed " + seed + " order differs in chunk " + chunkX + "," + chunkZ + " touching a grotto " + inside);
                    }
                }
                if (TRACE.size() == 2) {
                    int height = TRACE.get(0).size() / 256;
                    for (int index = 0; index < TRACE.get(0).size(); index++) {
                        if (!TRACE.get(0).get(index).equals(TRACE.get(1).get(index))) {
                            System.out.println(LOG + " diff x " + index / height / 16 + " z " + index / height % 16 + " y " + index % height + " " + TRACE.get(0).get(index) + " vs " + TRACE.get(1).get(index));
                        }
                    }
                }
                failures += mismatches;
                System.out.println(LOG + " seed " + seed + " orderMismatches " + mismatches + " of " + forward.size());
            }
        }
        return failures;
    }

    private static long hashes(HydrologyWindows.Target target, File out, int threads, File listed) throws Exception {
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(target.pack(), target.dimension(), LOG);
             RealPackProbeSupport.EngineSession session = workspace.openEngine(target.seed(), false, "hash")) {
            Engine engine = session.engine();
            List<Long> chunks = new ArrayList<>();
            Set<Long> touched = new HashSet<>();
            if (listed != null) {
                for (String line : Files.readAllLines(listed.toPath())) {
                    String[] parts = line.split("\\t");
                    chunks.add(Long.parseLong(parts[0]));
                }
            } else {
                HydrologySettings settings = settings(engine);
                HydrologyPlanHarness.Plans plans = plans(engine, settings, target.windows().grown(1));
                Set<Long> wanted = new TreeSet<>();
                for (Grotto grotto : grottos(plans, target.windows())) {
                    int[] bounds = grotto.bounds();
                    for (int chunkZ = (bounds[1] >> 4) - HASH_RING; chunkZ <= (bounds[3] >> 4) + HASH_RING; chunkZ++) {
                        for (int chunkX = (bounds[0] >> 4) - HASH_RING; chunkX <= (bounds[2] >> 4) + HASH_RING; chunkX++) {
                            wanted.add(GrottoVolume.key(chunkX, chunkZ));
                            if (chunkX >= (bounds[0] >> 4) - TOUCH_RING && chunkX <= (bounds[2] >> 4) + TOUCH_RING
                                    && chunkZ >= (bounds[1] >> 4) - TOUCH_RING && chunkZ <= (bounds[3] >> 4) + TOUCH_RING) {
                                touched.add(GrottoVolume.key(chunkX, chunkZ));
                            }
                        }
                    }
                }
                chunks.addAll(wanted);
            }
            Map<Long, Long> hashes = new ConcurrentHashMap<>();
            generate(engine, chunks, threads, new GrottoVolume(0), hashes);
            try (PrintWriter writer = new PrintWriter(new File(out, "hash-" + target.seed() + ".tsv"))) {
                for (long chunk : chunks) {
                    writer.println(chunk + "\t" + hashes.get(chunk) + "\t" + (touched.contains(chunk) ? 1 : 0));
                }
            }
            System.out.println(LOG + " seed " + target.seed() + " hashed " + chunks.size());
            return 0L;
        }
    }

    private static long joined(List<Grotto> grottos) {
        long joined = 0L;
        for (int a = 0; a < grottos.size(); a++) {
            for (int b = a + 1; b < grottos.size(); b++) {
                if (nearest(grottos.get(a), grottos.get(b)) <= 0D) {
                    joined++;
                }
            }
        }
        return joined;
    }

    private static double nearest(Grotto a, Grotto b) {
        double nearest = Double.POSITIVE_INFINITY;
        double factor = GrottoShape.radialMax(a.roughness());
        double warp = GrottoShape.warp(a.roughness());
        for (int i = 0; i < a.xs().length; i++) {
            for (int j = 0; j < b.xs().length; j++) {
                double apart = Math.hypot(a.xs()[i] - b.xs()[j], a.zs()[i] - b.zs()[j]) - (a.halfWidth()[i] + b.halfWidth()[j]) * factor - 2D * warp;
                nearest = Math.min(nearest, apart);
            }
        }
        return nearest;
    }

    private static long armBreach(List<Grotto> grottos, List<Reach> arms) {
        long near = 0L;
        for (Grotto grotto : grottos) {
            boolean close = false;
            for (Reach arm : arms) {
                for (int i = 0; i < grotto.xs().length && !close; i += 2) {
                    for (int j = 0; j < arm.xs().length && !close; j += 2) {
                        close = Math.hypot(grotto.xs()[i] - arm.xs()[j], grotto.zs()[i] - arm.zs()[j]) < grotto.halfWidth()[i] + arm.halfWidth()[j] + 6D;
                    }
                }
            }
            near += close ? 1L : 0L;
        }
        return near;
    }

    private static void generate(Engine engine, List<Long> chunks, int threads, GrottoVolume volume, Map<Long, Long> hashes) throws Exception {
        int height = engine.getTarget().getHeight();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>(chunks.size());
            for (long chunk : chunks) {
                futures.add(pool.submit(() -> {
                    int chunkX = (int) (chunk >> 32);
                    int chunkZ = (int) chunk;
                    Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, height, 16);
                    Hunk<NativeBiome> biomes = Hunk.newArrayHunk(16, height, 16);
                    engine.generate(chunkX << 4, chunkZ << 4, blocks, biomes, false);
                    hashes.put(chunk, hash(blocks, height));
                    if (chunk == TRACE_CHUNK) {
                        List<String> keys = new ArrayList<>();
                        for (int x = 0; x < 16; x++) {
                            for (int z = 0; z < 16; z++) {
                                for (int y = 0; y < height; y++) {
                                    NativeBlockState state = blocks.get(x, y, z);
                                    keys.add((state == null ? "air" : state.key()));
                                }
                            }
                        }
                        TRACE.add(keys);
                    }
                    if (volume.bottom > 0) {
                        volume.capture(chunk, blocks);
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }
    }

    private static long hash(Hunk<NativeBlockState> blocks, int height) {
        long hash = 0xcbf29ce484222325L;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < height; y++) {
                    NativeBlockState state = blocks.get(x, y, z);
                    String key = state == null ? "air" : state.key();
                    if (key.contains("amethyst")) {
                        key = "air";
                    }
                    hash = (hash ^ key.hashCode()) * 0x100000001b3L;
                }
            }
        }
        return hash;
    }

    private static final class Stats {
        long wet;
        long dry;
        long leaks;
        long flowed;
        long cutOff;
        long mismatch;
        long wetInRiver;
        long strayWater;
        double wallRun;
        double flatRoof;
        double flatRoofAlong;
        double multiSpan;
        double overhang;
        long mouthOpen;
        double skyOpen;
    }

    private static Stats stats(Engine engine, Grotto grotto, GrottoVolume volume, int sea) {
        Stats stats = new Stats();
        GrottoShape shape = new GrottoShape(grotto);
        int[] bounds = grotto.bounds();
        Set<Long> wetCells = new HashSet<>();
        long columns = 0L;
        long manySpans = 0L;
        long overhangs = 0L;
        long skyColumns = 0L;
        Map<Long, ChunkWaterRaster> rasters = new HashMap<>();
        Map<String, Integer> mismatchKinds = new TreeMap<>();
        for (int z = bounds[1]; z <= bounds[3]; z++) {
            for (int x = bounds[0]; x <= bounds[2]; x++) {
                if (!shape.near(x, z)) {
                    continue;
                }
                int spans = 0;
                boolean previous = false;
                boolean any = false;
                for (int y = shape.minY(); y <= shape.maxY(); y++) {
                    boolean inside = shape.inside(x, y, z);
                    if (inside && !previous) {
                        spans++;
                    }
                    previous = inside;
                    if (!inside) {
                        continue;
                    }
                    any = true;
                    if (!volume.known(x, y, z)) {
                        continue;
                    }
                    if (y <= sea) {
                        stats.wet++;
                        if (volume.water(x, y, z)) {
                            wetCells.add(cell(x, y, z));
                        } else {
                            stats.mismatch++;
                            mismatchKinds.merge("wet:" + volume.name(x, y, z) + (y >= sea - 2 ? ":top" : ":deep"), 1, Integer::sum);
                        }
                        ChunkWaterRaster raster = rasters.computeIfAbsent(GrottoVolume.key(x >> 4, z >> 4), chunk -> engine.getComplex().getHydrologyRuntime().raster((int) (chunk >> 32), (int) (long) chunk));
                        if (raster.role(x & 15, z & 15).wet()) {
                            stats.wetInRiver++;
                        }
                    } else {
                        stats.dry++;
                        if (volume.water(x, y, z)) {
                            stats.strayWater++;
                        }
                        if (volume.solid(x, y, z)) {
                            stats.mismatch++;
                            mismatchKinds.merge("dry:" + volume.name(x, y, z) + ":" + (y - sea) / 8, 1, Integer::sum);
                        }
                    }
                }
                if (any) {
                    columns++;
                    manySpans += spans > 1 ? 1L : 0L;
                    boolean over = false;
                    for (int y = sea + 1; y <= shape.maxY() && !over; y++) {
                        if (!shape.inside(x, y, z)) {
                            continue;
                        }
                        for (int[] side : SIDES) {
                            for (int up = 1; up <= 3 && !over; up++) {
                                over = !shape.inside(x, y + up, z) && shape.inside(x + side[0], y + up, z + side[1]) && y + up <= shape.maxY();
                            }
                        }
                    }
                    overhangs += over ? 1L : 0L;
                    boolean sky = true;
                    for (int y = sea + 1; y <= sea + GrottoVolume.LEVELS - BELOW - 1 && sky; y++) {
                        sky = !volume.solid(x, y, z);
                    }
                    skyColumns += sky ? 1L : 0L;
                }
            }
        }
        for (long cell : wetCells) {
            int x = cellX(cell);
            int y = cellY(cell);
            int z = cellZ(cell);
            boolean leak = volume.open(x, y - 1, z);
            for (int[] side : SIDES) {
                leak |= volume.open(x + side[0], y, z + side[1]);
            }
            stats.leaks += leak ? 1L : 0L;
        }
        if (stats.mismatch > 0L) {
            System.out.println(LOG + " mismatch " + grotto.mouthX() + "," + grotto.mouthZ() + " " + mismatchKinds);
        }
        stats.flowed = ticked(volume, wetCells, sea);
        stats.cutOff = cutOff(grotto, volume, wetCells, sea);
        section(grotto, volume, sea, stats);
        stats.multiSpan = columns == 0L ? 0D : (double) manySpans / columns;
        stats.overhang = columns == 0L ? 0D : (double) overhangs / columns;
        stats.skyOpen = columns == 0L ? 0D : (double) skyColumns / columns;
        stats.mouthOpen = mouthOpen(grotto, volume, sea);
        return stats;
    }

    private static long ticked(GrottoVolume volume, Set<Long> wetCells, int sea) {
        ArrayDeque<Long> frontier = new ArrayDeque<>(wetCells);
        Set<Long> flowed = new HashSet<>();
        Set<Long> seen = new HashSet<>(wetCells);
        while (!frontier.isEmpty() && flowed.size() < 100000) {
            long cell = frontier.poll();
            int x = cellX(cell);
            int y = cellY(cell);
            int z = cellZ(cell);
            for (int[] step : new int[][]{{0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
                int nx = x + step[0];
                int ny = y + step[1];
                int nz = z + step[2];
                long next = cell(nx, ny, nz);
                if (ny <= sea && volume.open(nx, ny, nz) && seen.add(next)) {
                    flowed.add(next);
                    frontier.add(next);
                }
            }
        }
        return flowed.size();
    }

    private static long cutOff(Grotto grotto, GrottoVolume volume, Set<Long> wetCells, int sea) {
        ArrayDeque<Long> frontier = new ArrayDeque<>();
        Set<Long> reached = new HashSet<>();
        int startX = (int) Math.floor(grotto.xs()[0]);
        int startZ = (int) Math.floor(grotto.zs()[0]);
        if (!volume.water(startX, sea, startZ)) {
            return wetCells.size();
        }
        long start = cell(startX, sea, startZ);
        reached.add(start);
        frontier.add(start);
        int[] bounds = grotto.bounds();
        while (!frontier.isEmpty()) {
            long cell = frontier.poll();
            int x = cellX(cell);
            int y = cellY(cell);
            int z = cellZ(cell);
            for (int[] step : new int[][]{{0, -1, 0}, {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
                int nx = x + step[0];
                int ny = y + step[1];
                int nz = z + step[2];
                if (nx < bounds[0] - MARGIN || nx > bounds[2] + MARGIN || nz < bounds[1] - MARGIN || nz > bounds[3] + MARGIN) {
                    continue;
                }
                long next = cell(nx, ny, nz);
                if (volume.water(nx, ny, nz) && reached.add(next)) {
                    frontier.add(next);
                }
            }
        }
        long cut = 0L;
        for (long cell : wetCells) {
            cut += reached.contains(cell) ? 0L : 1L;
        }
        return cut;
    }

    private static long mouthOpen(Grotto grotto, GrottoVolume volume, int sea) {
        long open = 0L;
        int end = Math.min(grotto.xs().length - 1, grotto.coast() + 8);
        for (int point = grotto.coast(); point <= end; point++) {
            open += volume.open((int) Math.floor(grotto.xs()[point]), sea + 2, (int) Math.floor(grotto.zs()[point])) ? 1L : 0L;
        }
        return open;
    }

    private static void section(Grotto grotto, GrottoVolume volume, int sea, Stats stats) {
        long wallCells = 0L;
        long wallInRuns = 0L;
        double flatSum = 0D;
        int sections = 0;
        double flatAlong = 0D;
        int lastCeiling = Integer.MIN_VALUE;
        double run = 0D;
        int start = Math.min(grotto.xs().length - 1, grotto.coast() + 6);
        for (int point = start; point < grotto.xs().length - 1; point++) {
            double dx = grotto.xs()[point + 1] - grotto.xs()[point];
            double dz = grotto.zs()[point + 1] - grotto.zs()[point];
            double length = Math.max(1e-3D, Math.hypot(dx, dz));
            double nx = -dz / length;
            double nz = dx / length;
            int[] ceilings = new int[2 * SECTION_HALF + 1];
            int[] left = new int[GrottoVolume.LEVELS];
            int[] right = new int[GrottoVolume.LEVELS];
            int centreY = sea + 2;
            int width = 0;
            for (int offset = -SECTION_HALF; offset <= SECTION_HALF; offset++) {
                int x = (int) Math.floor(grotto.xs()[point] + offset * nx);
                int z = (int) Math.floor(grotto.zs()[point] + offset * nz);
                int y = centreY;
                ceilings[offset + SECTION_HALF] = Integer.MIN_VALUE;
                if (!volume.open(x, y, z)) {
                    continue;
                }
                while (y < sea + 60 && volume.open(x, y + 1, z)) {
                    y++;
                }
                ceilings[offset + SECTION_HALF] = y;
                width++;
            }
            int centre = SECTION_HALF;
            int low = centre;
            int high = centre;
            while (low > 0 && ceilings[low - 1] != Integer.MIN_VALUE) {
                low--;
            }
            while (high < 2 * SECTION_HALF && ceilings[high + 1] != Integer.MIN_VALUE) {
                high++;
            }
            if (ceilings[centre] == Integer.MIN_VALUE || high - low < 2) {
                lastCeiling = Integer.MIN_VALUE;
                run = 0D;
                continue;
            }
            int longest = 1;
            int current = 1;
            for (int offset = low + 1; offset <= high; offset++) {
                current = ceilings[offset] == ceilings[offset - 1] ? current + 1 : 1;
                longest = Math.max(longest, current);
            }
            flatSum += (double) longest / (high - low + 1);
            sections++;
            run = ceilings[centre] == lastCeiling ? run + length : 0D;
            lastCeiling = ceilings[centre];
            flatAlong = Math.max(flatAlong, run);
            for (int side = -1; side <= 1; side += 2) {
                int edge = Integer.MIN_VALUE;
                int streak = 0;
                for (int y = sea + 1; y <= sea + 24; y++) {
                    int offset = 0;
                    int x = (int) Math.floor(grotto.xs()[point]);
                    int z = (int) Math.floor(grotto.zs()[point]);
                    if (!volume.open(x, y, z)) {
                        if (streak >= 4) {
                            wallInRuns += streak;
                        }
                        break;
                    }
                    while (Math.abs(offset) < SECTION_HALF) {
                        int nextX = (int) Math.floor(grotto.xs()[point] + (offset + side) * nx);
                        int nextZ = (int) Math.floor(grotto.zs()[point] + (offset + side) * nz);
                        if (!volume.open(nextX, y, nextZ)) {
                            break;
                        }
                        offset += side;
                    }
                    wallCells++;
                    if (offset == edge) {
                        streak++;
                    } else {
                        if (streak >= 4) {
                            wallInRuns += streak;
                        }
                        streak = 1;
                        edge = offset;
                    }
                }
                if (streak >= 4) {
                    wallInRuns += streak;
                }
            }
        }
        stats.wallRun = wallCells == 0L ? 0D : (double) wallInRuns / wallCells;
        stats.flatRoof = sections == 0 ? 0D : flatSum / sections;
        stats.flatRoofAlong = flatAlong;
    }

    private static long cell(int x, int y, int z) {
        return (x + 0x200000L) << 42 | (z + 0x200000L) << 20 | (y + 0x1000L);
    }

    private static int cellX(long cell) {
        return (int) ((cell >>> 42) - 0x200000L);
    }

    private static int cellZ(long cell) {
        return (int) (((cell >>> 20) & 0x3FFFFFL) - 0x200000L);
    }

    private static int cellY(long cell) {
        return (int) ((cell & 0xFFFFFL) - 0x1000L);
    }
}
