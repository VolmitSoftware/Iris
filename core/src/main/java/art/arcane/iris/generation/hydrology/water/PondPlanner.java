package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.Basin;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.CellHeap;
import art.arcane.iris.generation.hydrology.grid.D8Router;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.water.PondFlooder.Area;
import art.arcane.iris.generation.hydrology.water.PondSpillways.Spill;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class PondPlanner {
    private static final int LEVEL_ATTEMPTS = 3;
    private static final int LEVEL_ROUNDS = 16;
    private static final int REFINE_SAMPLES = 64;
    private static final long SALT_NATURAL = 0x504f4e444e4154L;
    private static final long SALT_SEEDED = 0x504f4e44534545L;
    private static final long SALT_CHAINED = 0x504f4e44434841L;
    private static final long SALT_LAKE = 0x504f4e444c414bL;
    private static final long SALT_KEEP = 0x504f4e444b4545L;
    private static final long SALT_FREEBOARD = 0x504f4e44465242L;

    private final HydrologySettings settings;
    private final CupCarver carver;
    private final PondFlooder flooder;

    public PondPlanner(HydrologySettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.carver = new CupCarver(settings);
        this.flooder = new PondFlooder(settings);
    }

    public CupSet subtractCups(DemGrid raw, WindowKey key, HydrologySampleBuffer samples, BitSet channelHint) {
        return carver.carve(raw, key, samples, channelHint);
    }

    public List<LakeCandidate> lakeCandidates(DemGrid raw, List<Basin> basins) {
        List<LakeCandidate> candidates = new ArrayList<>();
        for (Basin basin : basins) {
            if (qualifies(raw, basin, PondKind.LAKE)) {
                candidates.add(new LakeCandidate(raw.blockX(basin.floorIndex()), raw.blockZ(basin.floorIndex()),
                        raw.values()[basin.floorIndex()], raw.blockX(basin.spillIndex()), raw.blockZ(basin.spillIndex()),
                        basin.spillHeight(), radius(raw, basin), raw.cell(), worldCells(raw, basin)));
            }
        }
        return List.copyOf(candidates);
    }

    private static long[] worldCells(DemGrid raw, Basin basin) {
        long[] cells = new long[basin.cells().length];
        for (int index = 0; index < cells.length; index++) {
            int cell = basin.cells()[index];
            cells[index] = LakeCandidate.pack(Math.floorDiv(raw.blockX(cell), raw.cell()), Math.floorDiv(raw.blockZ(cell), raw.cell()));
        }
        Arrays.sort(cells);
        return cells;
    }

    public List<Pond> lakes(List<LakeCandidate> candidates, HeightLattice fine) {
        List<LakeCandidate> ordered = new ArrayList<>(candidates);
        ordered.sort(Comparator.comparingDouble(LakeCandidate::floorHeight).thenComparingInt(LakeCandidate::floorX)
                .thenComparingInt(LakeCandidate::floorZ));
        List<Pond> accepted = new ArrayList<>();
        for (LakeCandidate candidate : ordered) {
            Pond lake = lake(candidate, fine);
            if (lake != null && !overlapsAny(lake, accepted)) {
                accepted.add(lake);
            }
        }
        return List.copyOf(accepted);
    }

    public List<Pond> ponds(DemGrid raw, float[] filled, List<Basin> basins, List<Pond> regionLakes, HeightLattice fine,
                            CupSet cups) {
        if (filled.length != raw.values().length) {
            throw new IllegalArgumentException("Filled surface has " + filled.length + " cells, grid has " + raw.values().length);
        }
        List<Pond> accepted = new ArrayList<>();
        List<Candidate> candidates = new ArrayList<>();
        for (Basin basin : basins) {
            Candidate candidate = covered(raw, basin, regionLakes) ? null : candidate(raw, basin, cups, fine);
            if (candidate != null) {
                candidates.add(candidate);
            }
        }
        float[] heights = raw.values();
        candidates.sort(Comparator.<Candidate>comparingDouble(candidate -> heights[candidate.basin().floorIndex()])
                .thenComparingInt(Candidate::floorX).thenComparingInt(Candidate::floorZ));
        List<Candidate> kept = new ArrayList<>();
        List<Pond> measured = new ArrayList<>();
        for (Candidate candidate : candidates) {
            Pond pond = candidate.basin().belowSea() ? enclosed(measure(raw, fine, cups, candidate, settings.seaLevel()))
                    : measure(raw, fine, cups, candidate, Integer.MAX_VALUE);
            if (pond != null && !overlapsAny(pond, accepted) && !touchesLake(pond, regionLakes)) {
                accepted.add(pond);
                kept.add(candidate);
                measured.add(pond);
            }
        }
        settleChains(raw, filled, kept, measured, cups, fine);
        List<Pond> ponds = new ArrayList<>();
        for (Pond pond : measured) {
            if (pond != null) {
                ponds.add(pond);
            }
        }
        return List.copyOf(ponds);
    }

    public Pond reflood(DemGrid raw, HeightLattice fine, CupSet cups, Pond pond) {
        PondMask mask = pond.mask();
        int step = mask.step();
        int margin = Math.max(step, fine.cell());
        PondBox box = flooder.box(raw, fine, new Area(mask.originX() - margin, mask.originZ() - margin,
                mask.originX() + (mask.width() - 1) * step + margin, mask.originZ() + (mask.depth() - 1) * step + margin),
                cups, Math.max(1, step / fine.cell()));
        if (box == null) {
            return null;
        }
        float[] ground = box.ground();
        boolean[] inside = new boolean[ground.length];
        int floor = -1;
        for (int node = 0; node < ground.length; node++) {
            inside[node] = mask.contains(box.x(node), box.z(node));
            if (inside[node] && (floor < 0 || ground[node] < ground[floor])) {
                floor = node;
            }
        }
        int seaFloor = Math.max(settings.minY() + 1, settings.seaLevel());
        for (int level = pond.level(); level >= seaFloor && floor >= 0 && ground[floor] < level; level--) {
            boolean[] wet = flooder.floodWithin(box, ground, inside, floor, level);
            if (pond.damRaise() > 0 || PondShapes.contained(box, ground, wet, level)) {
                float lowest = PondShapes.lowestWet(ground, wet);
                return new Pond(pond.id(), pond.kind(), level, (int) Math.floor(lowest), pond.spillX(), pond.spillZ(), pond.spillHeight(),
                        PondShapes.mask(box, ground, wet, level), pond.outletReachId(), pond.damRaise(), pond.fluid(), pond.floorX(), pond.floorZ());
            }
        }
        return null;
    }


    private static boolean touchesLake(Pond pond, List<Pond> lakes) {
        PondMask mask = pond.mask();
        for (Pond lake : lakes) {
            for (int j = 0; j < mask.depth(); j++) {
                for (int i = 0; i < mask.width(); i++) {
                    int x = mask.originX() + i * mask.step();
                    int z = mask.originZ() + j * mask.step();
                    if (mask.contains(x, z) && lake.mask().grownContains(x, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean overlapsAny(Pond pond, List<Pond> accepted) {
        for (Pond other : accepted) {
            if (pond.mask().overlaps(other.mask())) {
                return true;
            }
        }
        return false;
    }

    private Candidate candidate(DemGrid raw, Basin basin, CupSet cups, HeightLattice fine) {
        PondKind kind = cups.kind(raw, basin);
        if (!basin.belowSea() && !qualifies(raw, basin, kind)) {
            return null;
        }
        int floorX = raw.blockX(basin.floorIndex());
        int floorZ = raw.blockZ(basin.floorIndex());
        HydrologySampleBuffer floor = sampleAt(fine, floorX, floorZ);
        if ((floor.permission()[0] & HydrologySampleBuffer.ALLOW_PONDS) == 0) {
            return null;
        }
        if (kind == PondKind.NATURAL && !basin.belowSea() && CellHash.unit(CellHash.mix(settings.seed(), SALT_KEEP, floorX, floorZ))
                >= Math.clamp(settings.ponds().natural().keep() * floor.pondDensity()[0], 0f, 1f) * settings.density()) {
            return null;
        }
        return new Candidate(basin, kind, floorX, floorZ, dryness(floor), fluid(floor));
    }

    private Pond lake(LakeCandidate candidate, HeightLattice fine) {
        if (CellHash.unit(CellHash.mix(settings.seed(), SALT_KEEP, candidate.floorX(), candidate.floorZ())) >= settings.density()) {
            return null;
        }
        HydrologySampleBuffer floor = sampleAt(fine, candidate.floorX(), candidate.floorZ());
        if ((floor.permission()[0] & HydrologySampleBuffer.ALLOW_PONDS) == 0) {
            return null;
        }
        return measureLake(fine, new LakeSite(candidate, dryness(floor), fluid(floor)));
    }

    private String fluid(HydrologySampleBuffer floor) {
        return floor.fluidProfile()[0] == null ? settings.ponds().fluid() : floor.fluidProfile()[0];
    }

    private static float dryness(HydrologySampleBuffer floor) {
        float wetness = floor.climateZoned()[0] ? floor.wetness()[0] : floor.rainfall()[0];
        return Math.clamp(1f - wetness, 0f, 1f);
    }

    private boolean qualifies(DemGrid raw, Basin basin, PondKind kind) {
        long area = (long) basin.cells().length * raw.cell() * raw.cell();
        HydrologySettings.NaturalPonds natural = settings.ponds().natural();
        HydrologySettings.Lakes lakes = settings.lakes();
        return switch (kind) {
            case LAKE -> lakes.enabled() && area >= lakes.minArea() && area <= lakes.maxArea() && basin.maxDepth() >= natural.minDepth()
                    && (long) basin.span(raw.width()) * raw.cell() <= LakeCandidate.MAX_EXTENT;
            case NATURAL -> natural.enabled() && area >= natural.minArea() && area <= natural.maxArea() && basin.maxDepth() >= natural.minDepth();
            case SEEDED, CHAINED -> true;
        };
    }

    private Pond measure(DemGrid raw, HeightLattice fine, CupSet cups, Candidate candidate, int levelCap) {
        int reach = 2 * radius(raw, candidate.basin());
        PondBox box = flooder.box(raw, fine, new Area(candidate.floorX() - reach, candidate.floorZ() - reach,
                candidate.floorX() + reach, candidate.floorZ() + reach), cups, 1);
        if (box == null) {
            return null;
        }
        int floor = box.descend(box.nearest(candidate.floorX(), candidate.floorZ()));
        if (box.border(floor)) {
            return null;
        }
        float[] ground = box.ground();
        Spill spill = PondSpillways.spill(box, ground, floor, null);
        int damRaise = 0;
        if (settings.ponds().dams().enabled() && !candidate.basin().belowSea() && spill.height() > ground[floor]) {
            ground = flooder.dam(box, ground, floor, spill.height());
            Spill raised = PondSpillways.spill(box, ground, floor, null);
            damRaise = (int) Math.floor(raised.height()) - (int) Math.floor(spill.height());
            spill = raised;
        }
        return flooded(candidate, box, ground, floor, spill, damRaise, levelCap, damRaise > 0 ? null : fine);
    }

    private Pond measureLake(HeightLattice fine, LakeSite site) {
        LakeCandidate lake = site.lake();
        int[] cells = lake.cellBox();
        int margin = LakeCandidate.BOUND_CELLS * lake.cell() + (lake.cell() >> 1);
        PondBox box = flooder.box(fine, new Area(cells[0] * lake.cell() - margin, cells[1] * lake.cell() - margin, cells[2] * lake.cell() + margin - 1,
                cells[3] * lake.cell() + margin - 1), CupSet.EMPTY, Math.max(1, PondShapes.LAKE_STEP / fine.cell()), lake);
        if (box == null) {
            return null;
        }
        int floor = box.descend(box.nearest(site.floorX(), site.floorZ()));
        if (box.escapes(floor)) {
            return null;
        }
        int[] parent = new int[box.ground().length];
        float[] drained = PondSpillways.drain(box, box.ground(), null, parent);
        Spill spill = PondSpillways.top(box, box.ground(), floor, parent);
        Spill refined = refineSpill(fine, box, drained, spill);
        if (refined != null && refined.height() < spill.height()) {
            spill = refined;
        }
        return flooded(site, box, box.ground(), floor, spill, 0, Integer.MAX_VALUE, null);
    }

    private Spill refineSpill(HeightLattice fine, PondBox box, float[] drained, Spill spill) {
        int step = fine.cell();
        int half = REFINE_SAMPLES / 2 * step;
        PondBox window = flooder.box(fine, new Area(spill.x() - half, spill.z() - half, spill.x() + half - step, spill.z() + half - step), CupSet.EMPTY, 1, null);
        if (window == null) {
            return null;
        }
        float[] ground = window.ground();
        float[] levels = ground.clone();
        boolean[] exits = new boolean[ground.length];
        boolean exitFound = false;
        int lowest = -1;
        for (int node = 0; node < ground.length; node++) {
            int coarse = box.nearest(window.x(node), window.z(node));
            if (box.x(coarse) != window.x(node) || box.z(coarse) != window.z(node)) {
                continue;
            }
            if (drained[coarse] < spill.height()) {
                exits[node] = true;
                levels[node] = drained[coarse];
                exitFound = true;
            } else if (ground[node] < spill.height() && (lowest < 0 || ground[node] < ground[lowest])) {
                lowest = node;
            }
        }
        return lowest < 0 || !exitFound ? null : PondSpillways.spill(window, levels, lowest, exits);
    }

    private Pond flooded(Site site, PondBox box, float[] ground, int floor, Spill spill, int damRaise, int levelCap, HeightLattice rim) {
        if (!(spill.height() > ground[floor]) || !(spill.height() > settings.seaLevel())) {
            return null;
        }
        int lowest = Math.max(settings.minY() + 1, settings.seaLevel());
        int level = Math.min(Math.min(Math.max(lowest, (int) Math.floor(spill.height()) - freeboard(site) - drawdown(site.dryness())),
                settings.maxY() - 1), levelCap);
        int failures = 0;
        for (int round = 0; round < LEVEL_ROUNDS && level >= lowest; round++) {
            if (!(ground[floor] < level)) {
                return null;
            }
            boolean[] wet = flooder.flood(box, ground, floor, level);
            if (wet == null || !PondShapes.contained(box, ground, wet, level)) {
                if (++failures >= LEVEL_ATTEMPTS) {
                    return null;
                }
                level--;
                continue;
            }
            PondMask mask = PondShapes.mask(box, ground, wet, level);
            int limit = rim == null ? level : Math.min(level, rimGround(rim, mask) + settings.deformation().maxFill());
            if (limit >= level) {
                return pond(site, level, ground, wet, spill, damRaise, mask);
            }
            level = limit;
        }
        return null;
    }

    private static int rimGround(HeightLattice lattice, PondMask mask) {
        Set<Long> columns = new LinkedHashSet<>();
        for (int j = 0; j < mask.depth(); j++) {
            for (int i = 0; i < mask.width(); i++) {
                if (!mask.node(i, j)) {
                    continue;
                }
                for (int axis = 0; axis < PondBox.AXIS_X.length; axis++) {
                    int ni = i + PondBox.AXIS_X[axis];
                    int nj = j + PondBox.AXIS_Z[axis];
                    if (!mask.node(ni, nj)) {
                        int x = mask.originX() + ni;
                        int z = mask.originZ() + nj;
                        columns.add(((long) x << 32) | (z & 0xFFFFFFFFL));
                    }
                }
            }
        }
        int[] xs = new int[columns.size()];
        int[] zs = new int[columns.size()];
        int index = 0;
        for (long column : columns) {
            xs[index] = (int) (column >> 32);
            zs[index] = (int) column;
            index++;
        }
        HydrologySampleBuffer samples = new HydrologySampleBuffer(xs.length);
        lattice.sampleColumns(xs, zs, samples);
        float lowest = Float.POSITIVE_INFINITY;
        for (int column = 0; column < xs.length; column++) {
            lowest = Math.min(lowest, samples.height()[column]);
        }
        return xs.length == 0 ? Integer.MAX_VALUE : (int) Math.floor(lowest);
    }

    private Pond pond(Site site, int level, float[] ground, boolean[] wet, Spill spill, int damRaise, PondMask mask) {
        float lowest = PondShapes.lowestWet(ground, wet);
        long id = CellHash.mix(settings.seed(), salt(site.kind()), site.floorX(), site.floorZ());
        return new Pond(id, site.kind(), level, (int) Math.floor(lowest), spill.x(), spill.z(), spill.height(),
                mask, 0L, damRaise, site.fluid(), site.floorX(), site.floorZ());
    }

    private static Pond enclosed(Pond pond) {
        return pond == null ? null : new Pond(pond.id(), pond.kind(), pond.level(), pond.floor(), pond.floorX(), pond.floorZ(), pond.level(),
                pond.mask(), pond.outletReachId(), pond.damRaise(), pond.fluid(), pond.floorX(), pond.floorZ());
    }

    private static boolean covered(DemGrid raw, Basin basin, List<Pond> lakes) {
        int x = raw.blockX(basin.floorIndex());
        int z = raw.blockZ(basin.floorIndex());
        for (Pond lake : lakes) {
            if (lake.mask().grownContains(x, z)) {
                return true;
            }
        }
        return false;
    }

    private void settleChains(DemGrid raw, float[] filled, List<Candidate> candidates, List<Pond> measured, CupSet cups,
                              HeightLattice fine) {
        int[] owner = new int[filled.length];
        Arrays.fill(owner, -1);
        List<Long> order = new ArrayList<>();
        for (int index = 0; index < candidates.size(); index++) {
            if (candidates.get(index).kind() == PondKind.CHAINED) {
                mark(candidates.get(index).basin(), owner, index);
                float level = filled[candidates.get(index).basin().floorIndex()];
                order.add(((long) ~CellHeap.sortable(level) << 32) | index);
            }
        }
        if (order.size() < 2) {
            return;
        }
        int[] receivers = D8Router.receivers(raw, filled, settings.seed());
        order.sort(Comparator.naturalOrder());
        for (long key : order) {
            int index = (int) key;
            while (measured.get(index) != null) {
                int target = downstream(receivers, owner, candidates.get(index).basin().spillIndex(), index);
                if (target < 0 || measured.get(target).level() < measured.get(index).level()) {
                    break;
                }
                Pond lowered = measure(raw, fine, cups, candidates.get(target), measured.get(index).level() - 1);
                measured.set(target, lowered);
                if (lowered == null) {
                    mark(candidates.get(target).basin(), owner, -1);
                }
            }
        }
    }

    private static int downstream(int[] receivers, int[] owner, int start, int self) {
        int cell = start;
        for (int steps = 0; cell >= 0 && steps < receivers.length; steps++) {
            if (owner[cell] >= 0 && owner[cell] != self) {
                return owner[cell];
            }
            cell = receivers[cell];
        }
        return -1;
    }

    private static void mark(Basin basin, int[] owner, int value) {
        for (int cell : basin.cells()) {
            owner[cell] = value;
        }
    }


    private int freeboard(Site site) {
        return CupCarver.pick(settings.ponds().freeboard(),
                CellHash.mix(settings.seed(), SALT_FREEBOARD, site.floorX(), site.floorZ()));
    }

    private int drawdown(float dryness) {
        return Math.round(settings.ponds().dryDrawdown() * dryness);
    }

    private static int radius(DemGrid raw, Basin basin) {
        int floorI = basin.floorIndex() % raw.width();
        int floorJ = basin.floorIndex() / raw.width();
        int cells = 0;
        for (int cell : basin.cells()) {
            cells = Math.max(cells, Math.max(Math.abs(cell % raw.width() - floorI), Math.abs(cell / raw.width() - floorJ)));
        }
        return (cells + 1) * raw.cell();
    }

    private static HydrologySampleBuffer sampleAt(HeightLattice fine, int x, int z) {
        int step = fine.cell();
        HydrologySampleBuffer sample = new HydrologySampleBuffer(1);
        fine.fill(Math.floorDiv(x + (step >> 1), step), Math.floorDiv(z + (step >> 1), step), 1, 1, sample);
        return sample;
    }

    private static long salt(PondKind kind) {
        return switch (kind) {
            case NATURAL -> SALT_NATURAL;
            case SEEDED -> SALT_SEEDED;
            case CHAINED -> SALT_CHAINED;
            case LAKE -> SALT_LAKE;
        };
    }

    private interface Site {
        PondKind kind();

        int floorX();

        int floorZ();

        float dryness();

        String fluid();
    }

    private record Candidate(Basin basin, PondKind kind, int floorX, int floorZ, float dryness, String fluid) implements Site {
    }

    private record LakeSite(LakeCandidate lake, float dryness, String fluid) implements Site {
        @Override
        public PondKind kind() {
            return PondKind.LAKE;
        }

        @Override
        public int floorX() {
            return lake.floorX();
        }

        @Override
        public int floorZ() {
            return lake.floorZ();
        }
    }
}
