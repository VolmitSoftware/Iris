package art.arcane.iris.probe;

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.hydrology.engine.HydrologyBinding;
import art.arcane.iris.generation.hydrology.engine.IrisHydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.engine.PackCavePassages;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.nativegen.GenerationWritePolicy;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Lists the grottos and sinking rivers of a real pack, or generates their chunks, checks the blocks and draws them. */
public final class WaterCaveProbe {
    private static final String LOG = "[water-cave-probe]";
    private static final int MARGIN = 28;

    private WaterCaveProbe() {
    }

    /** Arguments: plan, blocks or order; pack; dimension; seed; windows; output; threads; kind or all; most caves; x and z to start from. */
    public static void main(String[] arguments) {
        int code = 2;
        try {
            Request request = Request.parse(arguments);
            request.out().mkdirs();
            long failures = arguments[0].equals("plan") ? plan(request) : blocks(request, arguments[0].equals("order"));
            System.out.println(LOG + " failures=" + failures);
            code = failures == 0L ? 0 : 1;
        } catch (Throwable failure) {
            failure.printStackTrace(System.out);
        }
        System.exit(code);
    }

    private record Request(HydrologyWindows.Target target, File out, int threads, WaterCave.Kind kind, int most, int nearX, int nearZ) {
        static Request parse(String[] arguments) {
            HydrologyWindows.Target target = HydrologyWindows.Target.parse(arguments[1], arguments[2], arguments[3], arguments[4], "false");
            WaterCave.Kind kind = arguments.length > 7 && !arguments[7].equals("all") ? WaterCave.Kind.valueOf(arguments[7].toUpperCase(Locale.ROOT)) : null;
            return new Request(target, new File(arguments[5]), arguments.length > 6 ? Integer.parseInt(arguments[6]) : 6, kind,
                    arguments.length > 8 ? Integer.parseInt(arguments[8]) : Integer.MAX_VALUE, arguments.length > 9 ? Integer.parseInt(arguments[9]) : 0,
                    arguments.length > 10 ? Integer.parseInt(arguments[10]) : 0);
        }
    }

    private record Planned(List<WaterCave> caves, Map<Long, Reach> reaches, List<String> failures, int height) {
        static Planned of(Engine engine, Request request) {
            IrisDimension dimension = engine.getDimension();
            HydrologySettings settings = HydrologySettings.compile(dimension.getHydrology(), engine.getSeedManager().getBodies(), dimension.getFluidHeight(), 0, engine.getHeight());
            IrisHydrologyTerrainSource terrain = new IrisHydrologyTerrainSource(engine.getComplex(), dimension, settings, MultiBurst.hydrology,
                    MultiBurst.hydrology.parallelism(), HydrologyBinding.UNBOUND, PackCavePassages.of(engine, settings.underground().passages()));
            HydrologyPlanHarness.Plans plans = new HydrologyPlanHarness.Plans(settings, terrain, terrain::naturalSurface, request.target().windows());
            List<WaterCave> caves = new ArrayList<>();
            Map<Long, Reach> reaches = new HashMap<>();
            for (Map.Entry<WindowKey, WindowPlan> entry : plans.windowPlans().entrySet()) {
                entry.getValue().reaches().forEach(reach -> reaches.put(reach.id(), reach));
                if (request.target().windows().contains(entry.getKey())) {
                    caves.addAll(entry.getValue().caves());
                }
            }
            caves.removeIf(cave -> request.kind() != null && cave.kind() != request.kind());
            caves.sort(Comparator.comparingDouble(cave -> Math.hypot(cave.mouthX() - request.nearX(), cave.mouthZ() - request.nearZ())));
            return new Planned(caves, reaches, plans.failures(), engine.getTarget().getHeight());
        }
    }

    private static double length(WaterCave.Arm arm) {
        double total = 0D;
        for (int point = arm.mouth() + 1; point < arm.xs().length; point++) {
            total += Math.hypot(arm.xs()[point] - arm.xs()[point - 1], arm.zs()[point] - arm.zs()[point - 1]);
        }
        return total;
    }

    private static long plan(Request request) throws Exception {
        long seed = request.target().seed();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(request.target().pack(), request.target().dimension(), LOG);
             RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "plan");
             PrintWriter writer = new PrintWriter(new File(request.out(), "plan-" + seed + ".tsv"))) {
            Planned planned = Planned.of(session.engine(), request);
            writer.println("seed\tkind\tid\tmouthX\tmouthZ\tlevel\tend\tdrop\tlength\tarms\tholes\ttunnel\tfluid");
            Map<WaterCave.Kind, int[]> totals = new HashMap<>();
            for (WaterCave cave : planned.caves()) {
                WaterCave.Arm main = cave.main();
                int drop = main.level()[0] - main.level()[main.last()];
                writer.printf(Locale.ROOT, "%d\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%.0f\t%d\t%d\t%.0f\t%s%n", seed, cave.kind(), cave.id(), cave.mouthX(), cave.mouthZ(), cave.mouthLevel(),
                        main.level()[main.last()], drop, length(main), cave.arms().size(), cave.holes().size(),
                        cave.tunnel() == null ? 0D : Math.hypot(cave.tunnel().xs()[0] - cave.tunnel().xs()[cave.tunnel().xs().length - 1], cave.tunnel().zs()[0] - cave.tunnel().zs()[cave.tunnel().zs().length - 1]),
                        cave.fluid());
                int[] total = totals.computeIfAbsent(cave.kind(), kind -> new int[4]);
                total[0]++;
                total[1] += cave.tunnel() == null ? 0 : 1;
                total[2] += cave.arms().size() > 1 ? 1 : 0;
                total[3] += drop;
            }
            totals.forEach((kind, total) -> System.out.println(LOG + " seed " + seed + " " + kind + " " + total[0] + " leading on " + total[1] + " forked " + total[2]
                    + " mean drop " + total[3] / total[0]));
            planned.failures().forEach(failure -> System.out.println(LOG + " " + failure));
            return planned.failures().size();
        }
    }

    private static long blocks(Request request, boolean checkOrder) throws Exception {
        long seed = request.target().seed();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(request.target().pack(), request.target().dimension(), LOG)) {
            long failures;
            List<Long> chunks;
            Map<Long, Long> forward = new ConcurrentHashMap<>();
            try (RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "blocks")) {
                Engine engine = session.engine();
                Planned planned = Planned.of(engine, request);
                failures = planned.failures().size();
                List<WaterCave> caves = planned.caves().subList(0, Math.min(request.most(), planned.caves().size()));
                chunks = chunks(caves);
                BlockVolume volume = new BlockVolume(planned.height());
                NativeBlockState sea = GenerationWritePolicy.seaSurface(engine).fluid();
                boolean lavaSea = sea != null && sea.key().contains("lava");
                generate(engine, chunks, request.threads(), volume, forward);
                for (WaterCave cave : caves) {
                    WaterCaveChecks.Result result = new WaterCaveChecks(volume, cave, lavaSea).result();
                    failures += result.failures();
                    System.out.printf(Locale.ROOT, "%s seed %d %s %d,%d level %d wet %d dry %d falling %d notWater %d notOpen %d splashed %d escaped %d stilled %d cutOff %d sky %d boat %.2f walked %d away %d tunnel %s%n",
                            LOG, seed, cave.kind(), cave.mouthX(), cave.mouthZ(), cave.mouthLevel(), result.wet(), result.dry(), result.falling(), result.notWater(), result.notOpen(),
                            result.splashed(), result.escaped(), result.stilled(), result.cutOff(), result.sky(), result.boat(), result.walked(), result.away(), result.tunnel());
                    System.out.println(LOG + "   " + result.details());
                    new WaterCaveViews(volume, cave, planned.reaches().get(cave.riverId()))
                            .draw(new File(request.out(), cave.kind().name().toLowerCase(Locale.ROOT) + "-" + seed + "-" + cave.mouthX() + "_" + cave.mouthZ() + ".png"));
                }
                List<Throwable> reports = RealPackProbeSupport.settleAndDrain(engine);
                if (!reports.isEmpty()) {
                    RealPackProbeSupport.printReports(LOG, "blocks", reports);
                    failures += reports.size();
                }
            }
            return checkOrder ? failures + orderMismatches(workspace, seed, chunks, request.threads(), forward) : failures;
        }
    }

    private static long orderMismatches(RealPackProbeSupport.Workspace workspace, long seed, List<Long> chunks, int threads, Map<Long, Long> forward) throws Exception {
        List<Long> reversed = new ArrayList<>(chunks);
        Collections.reverse(reversed);
        Map<Long, Long> backward = new ConcurrentHashMap<>();
        try (RealPackProbeSupport.EngineSession second = workspace.openEngine(seed, false, "blocks-reverse")) {
            generate(second.engine(), reversed, Math.max(1, threads / 2), null, backward);
        }
        long mismatches = 0L;
        for (Map.Entry<Long, Long> entry : forward.entrySet()) {
            if (!entry.getValue().equals(backward.get(entry.getKey()))) {
                mismatches++;
                System.out.println(LOG + " order differs in chunk " + (int) (entry.getKey() >> 32) + "," + (int) (long) entry.getKey());
            }
        }
        System.out.println(LOG + " seed " + seed + " order mismatches " + mismatches + " of " + forward.size());
        return mismatches;
    }

    private static List<Long> chunks(List<WaterCave> caves) {
        Set<Long> chunks = new TreeSet<>();
        for (WaterCave cave : caves) {
            int[] bounds = cave.bounds();
            for (int chunkZ = (bounds[1] - MARGIN) >> 4; chunkZ <= (bounds[3] + MARGIN) >> 4; chunkZ++) {
                for (int chunkX = (bounds[0] - MARGIN) >> 4; chunkX <= (bounds[2] + MARGIN) >> 4; chunkX++) {
                    chunks.add(BlockVolume.key(chunkX, chunkZ));
                }
            }
        }
        return new ArrayList<>(chunks);
    }

    private static void generate(Engine engine, List<Long> chunks, int threads, BlockVolume volume, Map<Long, Long> hashes) throws Exception {
        int height = engine.getTarget().getHeight();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>(chunks.size());
            for (long chunk : chunks) {
                futures.add(pool.submit(() -> {
                    Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, height, 16);
                    Hunk<NativeBiome> biomes = Hunk.newArrayHunk(16, height, 16);
                    engine.generate((int) (chunk >> 32) << 4, (int) chunk << 4, blocks, biomes, false);
                    hashes.put(chunk, hash(blocks, height));
                    if (volume != null) {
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
                    String key = state == null || state.key().contains("amethyst") ? "air" : state.key();
                    hash = (hash ^ key.hashCode()) * 0x100000001b3L;
                }
            }
        }
        return hash;
    }
}
