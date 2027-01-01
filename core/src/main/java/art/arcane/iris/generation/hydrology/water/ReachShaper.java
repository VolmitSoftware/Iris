package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.LinkBlend;
import art.arcane.iris.generation.hydrology.raster.WaterHeads;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

public final class ReachShaper {
    private static final int SMOOTHING_PASSES = 2;
    private static final float WAIST = 0.5f;
    static final float PLUNGE_FLARE = 0.5f;
    public static final float OUTLET_LENGTH = 8f;
    private static final float LIP_MARGIN = 4f;
    private static final int LEAD_IN_REACH = 16;
    private static final float LIP_HALF_WIDTH = 1f;
    private static final long SALT_START = 0x52454143485354L;
    private static final long SALT_END = 0x524541434845L;
    private static final long SALT_COARSE_START = 0x434f4152534553L;
    private static final long SALT_COARSE_END = 0x434f415253454eL;
    private static final long SALT_SHAPE = 0x5348415045L;
    private static final long SALT_SPRING = 0x535052494e47L;

    private final HydrologySettings settings;
    private final DeltaPlanner deltas;

    public ReachShaper(HydrologySettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.deltas = new DeltaPlanner(settings);
    }

    public ShapedNetwork shape(WindowKey window, DemGrid filled, int[] receivers, float[] accumulation, BitSet channels, boolean[] ocean,
                               List<Pond> ponds, HeightLattice fine, long seed) {
        requireNetwork(filled, receivers, accumulation, channels, ocean);
        PondLookup lookup = new PondLookup(ponds);
        int[] pondAt = lookup.cells(filled);
        int[] outletCells = outletCells(filled, receivers, accumulation, channels, lookup, pondAt);
        BitSet outlets = new BitSet(receivers.length);
        for (int cell : outletCells) {
            if (cell >= 0) {
                outlets.set(cell);
            }
        }
        List<ReachTracer.Chain> chains = ShortRivers.without(filled, ReachTracer.trace(filled, receivers, channels, ocean, pondAt, outlets),
                accumulation, outlets, settings::tierFor);
        ReachFitter fitter = new ReachFitter(Objects.requireNonNull(fine, "fine"), lookup);
        List<ReachDraft> drafts = drafts(filled, accumulation, chains, lookup, fine.source().closed(), fitter, seed);
        link(drafts, SideRiverJoins.join(drafts, ReachTracer.downstream(chains)));
        int[] starts = ReachTracer.starts(chains);
        int[] outletDrafts = new int[outletCells.length];
        for (int pond = 0; pond < outletCells.length; pond++) {
            outletDrafts[pond] = outletCells[pond] < 0 ? -1 : ReachTracer.indexOf(starts, outletCells[pond]);
        }
        openPondLoops(drafts, ponds, outletDrafts);
        for (int outlet : outletDrafts) {
            if (outlet >= 0) {
                drafts.get(outlet).outlet = true;
            }
        }
        int[] sources = ReachGrader.outletPonds(outletDrafts, drafts.size());
        for (int index = 0; index < sources.length; index++) {
            if (leavesThroughALip(ponds, sources[index])) {
                hold(drafts.get(index), ponds.get(sources[index]).mask());
            }
        }
        ReachGrader.PondChain chain = pondChain(drafts, ponds, outletDrafts);
        int[] order = upstreamFirst(drafts, chain);
        int[] levels = ReachGrader.grade(drafts, order, settings.seaLevel(), settings.deformation().maxFill(), chain, seed);
        for (int index : order) {
            finish(drafts, drafts.get(index), settings.seaLevel(), seed);
        }
        for (int index = 0; index < sources.length; index++) {
            if (leavesThroughALip(ponds, sources[index])) {
                leadIn(drafts.get(index), ponds.get(sources[index]).mask());
            }
        }
        boolean[] touched = ConfluenceGrader.level(window, drafts, order);
        for (int index = 0; index < touched.length; index++) {
            if (touched[index]) {
                restyle(drafts.get(index), settings.seaLevel());
            }
        }
        List<Pond> linked = new ArrayList<>(ponds.size());
        for (int pond = 0; pond < ponds.size(); pond++) {
            Pond settled = lowered(ponds.get(pond), levels[pond]);
            linked.add(outletDrafts[pond] < 0 ? settled : settled.withOutletReachId(drafts.get(outletDrafts[pond]).id));
        }
        List<Reach> reaches = reaches(drafts);
        reaches.addAll(deltas.plan(drafts, reaches, linked, fine, seed));
        return new ShapedNetwork(reaches, linked);
    }

    public List<Reach> coarsePaths(DemGrid filled, int[] receivers, float[] accumulation, BitSet channels, boolean[] ocean, long seed) {
        requireNetwork(filled, receivers, accumulation, channels, ocean);
        List<ReachTracer.Chain> chains = ShortRivers.without(filled, ReachTracer.trace(filled, receivers, channels, ocean, null, new BitSet()),
                accumulation, new BitSet(), settings::tierFor);
        int[] downstream = ReachTracer.downstream(chains);
        long[] ids = new long[chains.size()];
        for (int index = 0; index < ids.length; index++) {
            ids[index] = id(seed, SALT_COARSE_START, SALT_COARSE_END, filled, chains.get(index));
        }
        boolean[] fed = new boolean[chains.size()];
        for (int target : downstream) {
            if (target >= 0) {
                fed[target] = true;
            }
        }
        List<Reach> paths = new ArrayList<>(chains.size());
        for (int index = 0; index < ids.length; index++) {
            paths.add(coarsePath(filled, accumulation, chains.get(index), ids[index], downstream[index] < 0 ? 0L : ids[downstream[index]], fed[index]));
        }
        return List.copyOf(paths);
    }

    private Reach coarsePath(DemGrid grid, float[] accumulation, ReachTracer.Chain chain, long id, long downstreamId, boolean fed) {
        int[] cells = chain.cells();
        int count = cells.length;
        float[] catchment = catchments(accumulation, chain);
        HydrologyTier tier = settings.tierFor(catchment[count - 1]);
        float[] xs = new float[count];
        float[] zs = new float[count];
        int[] grade = new int[count];
        float[] halfWidth = new float[count];
        float[] depth = new float[count];
        ReachStyle[] style = new ReachStyle[count];
        for (int point = 0; point < count; point++) {
            xs[point] = grid.blockX(cells[point]);
            zs[point] = grid.blockZ(cells[point]);
            grade[point] = Math.max(settings.seaLevel(), (int) Math.floor(grid.values()[cells[point]]) - tier.inset());
            halfWidth[point] = tier.halfWidth(catchment[point]);
            depth[point] = tier.depth(halfWidth[point]);
            style[point] = ReachStyle.RUN;
        }
        if (chain.end() == ReachTracer.End.OCEAN) {
            style[count - 1] = ReachStyle.MOUTH;
        }
        return new Reach(id, tier, downstreamId, xs, zs, grade, halfWidth, depth, style, catchment[count - 1])
                .withSourceCatchment(fed ? catchment[0] : 0f);
    }

    private List<ReachDraft> drafts(DemGrid grid, float[] accumulation, List<ReachTracer.Chain> chains, PondLookup ponds, ClosedGround closed,
                                    ReachFitter fitter, long seed) {
        float[][] catchments = new float[chains.size()][];
        HydrologyTier[] tiers = new HydrologyTier[chains.size()];
        for (int index = 0; index < tiers.length; index++) {
            catchments[index] = catchments(accumulation, chains.get(index));
            tiers[index] = settings.tierFor(catchments[index][catchments[index].length - 1]);
        }
        WindingCourses.Course[] courses = WindingCourses.draw(grid, chains, catchments, tiers, ponds, closed, seed);
        List<ReachDraft> drafts = new ArrayList<>(chains.size());
        for (int index = 0; index < tiers.length; index++) {
            ReachTracer.Chain chain = chains.get(index);
            float[] catchment = catchments[index];
            boolean drainsToTheSea = chain.end() == ReachTracer.End.OCEAN;
            long shapeSeed = CellHash.mix(seed, SALT_SHAPE, grid.blockX(chain.start()), grid.blockZ(chain.start()));
            ReachFitter.Fitted fitted = courses[index] == null ? fitter.fit(grid, chain.cells(), catchment, tiers[index], shapeSeed, drainsToTheSea)
                    : fitter.fit(courses[index], tiers[index], drainsToTheSea);
            int endLevel = chain.end() == ReachTracer.End.POND ? ponds.pond(chain.pond()).level() : Integer.MIN_VALUE;
            drafts.add(new ReachDraft(chain, id(seed, SALT_START, SALT_END, grid, chain), tiers[index], catchment[catchment.length - 1], endLevel, fitted));
        }
        return drafts;
    }

    static float[] catchments(float[] accumulation, ReachTracer.Chain chain) {
        int[] cells = chain.cells();
        float[] catchment = new float[cells.length];
        int ownCells = cells.length - chain.joinedCells();
        for (int point = 0; point < ownCells; point++) {
            catchment[point] = accumulation[cells[point]];
        }
        Arrays.fill(catchment, ownCells, cells.length, catchment[ownCells - 1]);
        return catchment;
    }

    private static void link(List<ReachDraft> drafts, int[] downstream) {
        int[] counts = new int[drafts.size()];
        for (int target : downstream) {
            if (target >= 0) {
                counts[target]++;
            }
        }
        for (int index = 0; index < counts.length; index++) {
            drafts.get(index).incoming = new int[counts[index]];
        }
        Arrays.fill(counts, 0);
        for (int index = 0; index < downstream.length; index++) {
            int target = downstream[index];
            drafts.get(index).downstream = target;
            if (target >= 0) {
                drafts.get(target).incoming[counts[target]++] = index;
            }
        }
    }

    private static ReachGrader.PondChain pondChain(List<ReachDraft> drafts, List<Pond> ponds, int[] outletDrafts) {
        int[] levels = new int[ponds.size()];
        boolean[] fixed = new boolean[ponds.size()];
        for (int pond = 0; pond < levels.length; pond++) {
            levels[pond] = ponds.get(pond).level();
            fixed[pond] = ponds.get(pond).kind() == PondKind.LAKE;
        }
        int[] inflowPond = new int[drafts.size()];
        for (int index = 0; index < inflowPond.length; index++) {
            ReachTracer.Chain chain = drafts.get(index).chain;
            inflowPond[index] = chain.end() == ReachTracer.End.POND ? chain.pond() : -1;
        }
        return new ReachGrader.PondChain(levels, fixed, inflowPond, outletDrafts);
    }

    private static Pond lowered(Pond pond, int level) {
        if (level >= pond.level()) {
            return pond;
        }
        return new Pond(pond.id(), pond.kind(), level, pond.floor(), pond.spillX(), pond.spillZ(), pond.spillHeight(), pond.mask(),
                pond.outletReachId(), pond.damRaise(), pond.fluid(), pond.floorX(), pond.floorZ());
    }

    private static void openPondLoops(List<ReachDraft> drafts, List<Pond> ponds, int[] outletDrafts) {
        int count = drafts.size();
        byte[] state = new byte[count];
        int[] path = new int[count];
        for (int start = 0; start < count; start++) {
            int length = 0;
            int index = start;
            while (index >= 0 && state[index] == 0) {
                state[index] = 1;
                path[length++] = index;
                index = onward(drafts, ponds, outletDrafts, index);
            }
            if (index >= 0 && state[index] == 1) {
                outletDrafts[lowestPondOnLoop(drafts, ponds, outletDrafts, index)] = -1;
            }
            for (int step = 0; step < length; step++) {
                state[path[step]] = 2;
            }
        }
    }

    private static int lowestPondOnLoop(List<ReachDraft> drafts, List<Pond> ponds, int[] outletDrafts, int entry) {
        int lowest = -1;
        int index = entry;
        do {
            ReachTracer.Chain chain = drafts.get(index).chain;
            if (drafts.get(index).downstream < 0 && chain.end() == ReachTracer.End.POND) {
                int pond = chain.pond();
                if (lowest < 0 || ponds.get(pond).level() < ponds.get(lowest).level()
                        || ponds.get(pond).level() == ponds.get(lowest).level() && pond < lowest) {
                    lowest = pond;
                }
            }
            index = onward(drafts, ponds, outletDrafts, index);
        } while (index != entry);
        return lowest;
    }

    private static int onward(List<ReachDraft> drafts, List<Pond> ponds, int[] outletDrafts, int index) {
        ReachDraft draft = drafts.get(index);
        if (draft.downstream >= 0) {
            return draft.downstream;
        }
        if (draft.chain.end() != ReachTracer.End.POND || ponds.get(draft.chain.pond()).kind() == PondKind.LAKE) {
            return -1;
        }
        return outletDrafts[draft.chain.pond()];
    }

    private static int[] upstreamFirst(List<ReachDraft> drafts, ReachGrader.PondChain chain) {
        int count = drafts.size();
        int[] pending = new int[count];
        int[] order = new int[count];
        int size = 0;
        for (int index = 0; index < count; index++) {
            pending[index] += drafts.get(index).incoming.length;
            int outlet = chain.outletOf(chain.inflowPond()[index]);
            if (outlet >= 0) {
                pending[outlet]++;
            }
        }
        for (int index = 0; index < count; index++) {
            if (pending[index] == 0) {
                order[size++] = index;
            }
        }
        for (int head = 0; head < size; head++) {
            int done = order[head];
            int downstream = drafts.get(done).downstream;
            if (downstream >= 0 && --pending[downstream] == 0) {
                order[size++] = downstream;
            }
            int outlet = chain.outletOf(chain.inflowPond()[done]);
            if (outlet >= 0 && --pending[outlet] == 0) {
                order[size++] = outlet;
            }
        }
        if (size == count) {
            return order;
        }
        throw new IllegalStateException("Reach and pond links loop through " + (count - size) + " of " + count + " reaches");
    }

    private static boolean leavesThroughALip(List<Pond> ponds, int source) {
        return source >= 0 && ponds.get(source).kind() != PondKind.LAKE;
    }

    private static void hold(ReachDraft draft, PondMask mask) {
        draft.held = new boolean[draft.xs.length];
        draft.held[0] = true;
        for (int point = 1; point < draft.xs.length; point++) {
            if (!nearLip(mask, draft.xs[point], draft.zs[point], draft.tier.halfWidth(draft.catchments[point]))) {
                return;
            }
            draft.held[point] = true;
        }
    }

    public static boolean nearLip(PondMask mask, float x, float z, float halfWidth) {
        return mask.nearest(x, z, halfWidth + 1f + LIP_MARGIN) != null;
    }

    private static void leadIn(ReachDraft draft, PondMask mask) {
        if (mask.contains(Math.round(draft.xs[0]), Math.round(draft.zs[0]))) {
            return;
        }
        PondMask.Cell anchor = mask.nearest(draft.xs[0], draft.zs[0], LEAD_IN_REACH);
        if (anchor == null || foldsBack(draft, anchor)) {
            return;
        }
        draft.xs = prepend(draft.xs, anchor.x());
        draft.zs = prepend(draft.zs, anchor.z());
        draft.catchments = prepend(draft.catchments, draft.catchments[0]);
        draft.halfWidth = prepend(draft.halfWidth, draft.halfWidth[0]);
        draft.depth = prepend(draft.depth, draft.depth[0]);
        draft.grade = prepend(draft.grade, draft.grade[0]);
        draft.ocean = prepend(draft.ocean, false);
        draft.outletZone = prepend(draft.outletZone, true);
        draft.held = prepend(draft.held, true);
        ReachStyle[] style = new ReachStyle[draft.style.length + 1];
        style[0] = draft.style[0];
        System.arraycopy(draft.style, 0, style, 1, draft.style.length);
        draft.style = style;
    }

    private static boolean foldsBack(ReachDraft draft, PondMask.Cell anchor) {
        float along = (float) Math.hypot(draft.xs[0] - anchor.x(), draft.zs[0] - anchor.z());
        for (int point = 1; point < draft.xs.length; point++) {
            along += (float) Math.hypot(draft.xs[point] - draft.xs[point - 1], draft.zs[point] - draft.zs[point - 1]);
            float gap = 2f * (draft.halfWidth[point] + 1f);
            float apart = (float) Math.hypot(draft.xs[point] - anchor.x(), draft.zs[point] - anchor.z());
            if (apart < gap && along >= apart + gap) {
                return true;
            }
        }
        return false;
    }

    private static float[] prepend(float[] values, float first) {
        float[] result = new float[values.length + 1];
        result[0] = first;
        System.arraycopy(values, 0, result, 1, values.length);
        return result;
    }

    private static int[] prepend(int[] values, int first) {
        int[] result = new int[values.length + 1];
        result[0] = first;
        System.arraycopy(values, 0, result, 1, values.length);
        return result;
    }

    private static boolean[] prepend(boolean[] values, boolean first) {
        boolean[] result = new boolean[values.length + 1];
        result[0] = first;
        System.arraycopy(values, 0, result, 1, values.length);
        return result;
    }

    private static void finish(List<ReachDraft> drafts, ReachDraft draft, int seaLevel, long seed) {
        draft.outletZone = new boolean[draft.xs.length];
        float[] distance = distances(draft.xs, draft.zs);
        for (int point = 0; point < distance.length; point++) {
            draft.outletZone[point] = draft.outlet && distance[point] <= OUTLET_LENGTH;
        }
        smooth(draft);
        draft.fromSource = draft.outlet ? Float.POSITIVE_INFINITY : 0f;
        float upstream = 0f;
        float feederEnd = 0f;
        for (int index : draft.incoming) {
            ReachDraft feeder = drafts.get(index);
            draft.fromSource = Math.max(draft.fromSource, feeder.fromSource + length(feeder));
            upstream = Math.max(upstream, feeder.maxHalfWidth);
            feederEnd = Math.max(feederEnd, feeder.halfWidth[feeder.halfWidth.length - 1]);
        }
        restyle(draft, seaLevel);
        widths(draft, upstream, feederEnd, seed);
    }

    static void smooth(ReachDraft draft) {
        for (int pass = 0; pass < SMOOTHING_PASSES; pass++) {
            chaikin(draft);
        }
        unfold(draft);
    }

    private static void restyle(ReachDraft draft, int seaLevel) {
        draft.style = styles(draft.grade, draft.ocean, draft.fixed(), draft.tier.waterfallMinDrop(), seaLevel, draft.tier.stepHeight());
    }

    private static void chaikin(ReachDraft draft) {
        int count = draft.xs.length;
        int size = 2 * count;
        float[] xs = new float[size];
        float[] zs = new float[size];
        float[] catchments = new float[size];
        int[] grade = new int[size];
        boolean[] ocean = new boolean[size];
        boolean[] outletZone = new boolean[size];
        boolean[] held = draft.held == null ? null : new boolean[size];
        for (int segment = 0; segment < count - 1; segment++) {
            int near = 1 + 2 * segment;
            int far = near + 1;
            xs[near] = 0.75f * draft.xs[segment] + 0.25f * draft.xs[segment + 1];
            xs[far] = 0.25f * draft.xs[segment] + 0.75f * draft.xs[segment + 1];
            zs[near] = 0.75f * draft.zs[segment] + 0.25f * draft.zs[segment + 1];
            zs[far] = 0.25f * draft.zs[segment] + 0.75f * draft.zs[segment + 1];
            catchments[near] = 0.75f * draft.catchments[segment] + 0.25f * draft.catchments[segment + 1];
            catchments[far] = 0.25f * draft.catchments[segment] + 0.75f * draft.catchments[segment + 1];
            carryStep(draft, segment, near, grade, ocean, outletZone, held);
            carryStep(draft, segment + 1, far, grade, ocean, outletZone, held);
        }
        xs[0] = draft.xs[0];
        zs[0] = draft.zs[0];
        catchments[0] = draft.catchments[0];
        carryStep(draft, 0, 0, grade, ocean, outletZone, held);
        xs[size - 1] = draft.xs[count - 1];
        zs[size - 1] = draft.zs[count - 1];
        catchments[size - 1] = draft.catchments[count - 1];
        carryStep(draft, count - 1, size - 1, grade, ocean, outletZone, held);
        draft.xs = xs;
        draft.zs = zs;
        draft.catchments = catchments;
        draft.grade = grade;
        draft.ocean = ocean;
        draft.outletZone = outletZone;
        draft.held = held;
    }

    /** The points of a river that stay when the places where it folds back on itself are cut short. */
    static int[] unfolded(ReachDraft draft) {
        int count = draft.xs.length;
        int[] kept = new int[count];
        float[] along = new float[count];
        int size = 1;
        for (int point = 1; point < count; point++) {
            float gap = 2f * (draft.tier.halfWidth(draft.catchments[point]) + 1f);
            int last = kept[size - 1];
            float total = along[size - 1] + (float) Math.hypot(draft.xs[point] - draft.xs[last], draft.zs[point] - draft.zs[last]);
            int cut = size;
            for (int index = size - 2; index >= 0; index--) {
                int from = kept[index];
                float dx = draft.xs[point] - draft.xs[from];
                float dz = draft.zs[point] - draft.zs[from];
                if (dx * dx + dz * dz >= gap * gap) {
                    continue;
                }
                float apart = (float) Math.sqrt(dx * dx + dz * dz);
                if (total - along[index] >= apart + gap) {
                    cut = index + 1;
                }
            }
            if (cut < size) {
                int from = kept[cut - 1];
                total = along[cut - 1] + (float) Math.hypot(draft.xs[point] - draft.xs[from], draft.zs[point] - draft.zs[from]);
            }
            size = cut;
            kept[size] = point;
            along[size] = total;
            size++;
        }
        return Arrays.copyOf(kept, size);
    }

    private static void unfold(ReachDraft draft) {
        int[] kept = unfolded(draft);
        int size = kept.length;
        if (size == draft.xs.length) {
            return;
        }
        float[] xs = new float[size];
        float[] zs = new float[size];
        float[] catchments = new float[size];
        int[] grade = new int[size];
        boolean[] ocean = new boolean[size];
        boolean[] outletZone = new boolean[size];
        boolean[] held = draft.held == null ? null : new boolean[size];
        for (int index = 0; index < size; index++) {
            carryStep(draft, kept[index], index, grade, ocean, outletZone, held);
            xs[index] = draft.xs[kept[index]];
            zs[index] = draft.zs[kept[index]];
            catchments[index] = draft.catchments[kept[index]];
        }
        draft.xs = xs;
        draft.zs = zs;
        draft.catchments = catchments;
        draft.grade = grade;
        draft.ocean = ocean;
        draft.outletZone = outletZone;
        draft.held = held;
    }

    private static void carryStep(ReachDraft draft, int from, int to, int[] grade, boolean[] ocean, boolean[] outletZone, boolean[] held) {
        grade[to] = draft.grade[from];
        ocean[to] = draft.ocean[from];
        outletZone[to] = draft.outletZone[from];
        if (held != null) {
            held[to] = draft.held[from];
        }
    }

    static void widths(ReachDraft draft, float upstream, float feederEnd, long seed) {
        int count = draft.xs.length;
        boolean flare = draft.incoming.length > 0 && !draft.outlet;
        boolean head = draft.incoming.length == 0 && !draft.outlet;
        HydrologyTier.Form form = draft.tier.form();
        int growth = form.source().growth();
        double springShape = head ? CellHash.unit(CellHash.mix(seed, SALT_SPRING, Math.round(draft.xs[0]), Math.round(draft.zs[0]))) : 0.0;
        float waterShare = form.hasRiverbed() ? form.riverbed().water() : 1f;
        float[] distance = distances(draft.xs, draft.zs);
        Opening estuary = draft.chain.end() == ReachTracer.End.OCEAN ? estuaryOpening(draft.tier.estuary(), draft.ocean, distance)
                : Opening.closed(count);
        float widening = (draft.tier.estuary().flare() - 1f) * estuary.share();
        float[] plunge = plungeFlare(draft.grade, draft.style, draft.ocean, distance, ReachGrader.protectedStart(draft), draft.tier.waterfallMinDrop());
        float running = upstream;
        draft.halfWidth = new float[count];
        draft.depth = new float[count];
        float variation = draft.tier.form().widthVariation();
        for (int point = 0; point < count; point++) {
            float swing = WidthSwing.factor(seed, draft.xs[point], draft.zs[point], variation);
            float law = draft.tier.halfWidth(draft.catchments[point]) * swing;
            if (flare) {
                law = LinkBlend.blend(feederEnd, law * grownPastJoins(draft, distance[point]), distance[point]);
            } else if (head) {
                law *= Math.min(1f, distance[point] / growth);
            }
            float lip = draft.held != null && draft.held[point] ? LIP_HALF_WIDTH : 0f;
            float channel = Math.max(Math.max(law, WAIST * running), lip);
            // A local spring, like a plunge pool, must not widen all the reaches below it.
            running = Math.max(running, channel);
            if (head && !draft.ocean[point] && distance[point] < growth) {
                float minimum = (float) SpringProfile.minimumHalfWidth(distance[point], growth, springShape, waterShare, draft.tier.maxHalfWidth());
                channel = Math.max(channel, minimum);
            }
            float flared = Math.max(channel, Math.min(draft.tier.maxHalfWidth(), channel * (1f + plunge[point])));
            float progress = estuary.progress()[point];
            draft.halfWidth[point] = Math.min(HydrologySettings.MAX_HALF_WIDTH, flared * (1f + widening * progress));
            float depth = draft.tier.depth(flared / swing);
            draft.depth[point] = depth + (HydrologyTier.MINIMUM_DEPTH - depth) * progress;
        }
        draft.maxHalfWidth = running;
    }

    /** Share of its full width a fed reach has. Only a river that takes longer than usual to grow is still growing past its first join. */
    private static float grownPastJoins(ReachDraft draft, float distance) {
        int growth = draft.tier.form().source().growth();
        return growth <= HydrologyTier.Source.DEFAULT.growth() ? 1f : Math.min(1f, (draft.fromSource + distance) / growth);
    }

    private static float length(ReachDraft draft) {
        float[] distance = distances(draft.xs, draft.zs);
        return distance[distance.length - 1];
    }

    static float[] plungeFlare(int[] grade, ReachStyle[] style, boolean[] ocean, float[] distance, float protectedLength, int waterfallMinDrop) {
        int count = grade.length;
        float[] flare = new float[count];
        for (int foot = 1; foot < count - 1; foot++) {
            int drop = grade[foot - 1] - grade[foot];
            if (style[foot] != ReachStyle.WATERFALL || drop < waterfallMinDrop) {
                continue;
            }
            float length = StepPools.plungeLength(drop);
            for (int point = foot; point < count - 1 && !ocean[point] && distance[point] - distance[foot] < length; point++) {
                if (distance[point] > protectedLength) {
                    float share = (distance[point] - distance[foot]) / length;
                    flare[point] = Math.max(flare[point], PLUNGE_FLARE * (1f - share * share * (3f - 2f * share)));
                }
            }
        }
        return flare;
    }

    static Opening estuaryOpening(HydrologyTier.Estuary estuary, boolean[] ocean, float[] distance) {
        int count = distance.length;
        if (estuary.length() == 0) {
            return Opening.closed(count);
        }
        float mouth = distance[count - 1];
        int start = count - 1;
        while (start > 0 && ocean[start - 1] && mouth - distance[start - 1] <= estuary.length()) {
            start--;
        }
        float first = towardMouth(mouth - distance[start], estuary.length());
        float share = 1f - first * first;
        if (start == count - 1 || share <= 0f) {
            return Opening.closed(count);
        }
        float[] progress = new float[count];
        for (int point = start + 1; point < count; point++) {
            float toward = towardMouth(mouth - distance[point], estuary.length());
            progress[point] = (toward * toward - first * first) / share;
        }
        return new Opening(progress, share);
    }

    private static float towardMouth(float remaining, int length) {
        return Math.clamp(1f - remaining / length, 0f, 1f);
    }

    public static ReachStyle[] styles(int[] grade, boolean[] ocean, boolean[] outletZone, int waterfallMinDrop, int seaLevel, int stepHeight) {
        ReachStyle[] styles = new ReachStyle[grade.length];
        for (int point = 0; point < grade.length; point++) {
            int drop = point == 0 ? 0 : grade[point - 1] - grade[point];
            styles[point] = style(drop, waterfallMinDrop, ocean[point], outletZone[point]);
            if (drop == 1 && !ocean[point] && outletZone[point - 1]
                    && WaterHeads.snap(grade[point - 1], seaLevel, stepHeight) - WaterHeads.snap(grade[point], seaLevel, stepHeight) >= 2) {
                styles[point] = ReachStyle.CASCADE;
            }
        }
        for (int point = 1; point < grade.length; point++) {
            if (styles[point] == ReachStyle.MOUTH && styles[point - 1] != ReachStyle.MOUTH
                    && grade[point - 1] - grade[point] >= waterfallMinDrop) {
                styles[point - 1] = ReachStyle.WATERFALL;
            }
        }
        return styles;
    }

    private static ReachStyle style(int drop, int waterfallMinDrop, boolean mouth, boolean outlet) {
        if (mouth) {
            return ReachStyle.MOUTH;
        }
        if (drop >= waterfallMinDrop) {
            return ReachStyle.WATERFALL;
        }
        if (drop >= 2) {
            return ReachStyle.CASCADE;
        }
        if (outlet) {
            return ReachStyle.POND_OUTLET;
        }
        return drop == 1 ? ReachStyle.RIFFLE : ReachStyle.RUN;
    }

    private static List<Reach> reaches(List<ReachDraft> drafts) {
        List<Reach> reaches = new ArrayList<>(drafts.size());
        for (ReachDraft draft : drafts) {
            long downstreamId = draft.downstream < 0 ? 0L : drafts.get(draft.downstream).id;
            reaches.add(new Reach(draft.id, draft.tier, downstreamId, draft.xs, draft.zs, draft.grade, draft.halfWidth, draft.depth,
                    draft.style, draft.catchment));
        }
        return reaches;
    }

    private static int[] outletCells(DemGrid grid, int[] receivers, float[] accumulation, BitSet channels, PondLookup ponds,
                                     int[] pondAt) {
        int[] exits = new int[ponds.size()];
        float[] outflow = new float[ponds.size()];
        Arrays.fill(exits, -1);
        for (int cell = 0; cell < receivers.length; cell++) {
            int pond = pondAt[cell];
            int receiver = receivers[cell];
            if (pond >= 0 && receiver >= 0 && pondAt[receiver] != pond
                    && drains(grid, ponds.pond(pond), accumulation[cell], receiver, outflow[pond], exits[pond])) {
                exits[pond] = receiver;
                outflow[pond] = accumulation[cell];
            }
        }
        int[] outlets = new int[ponds.size()];
        for (int pond = 0; pond < outlets.length; pond++) {
            int exit = exits[pond] >= 0 ? exits[pond] : cellAt(grid, ponds.pond(pond).spillX(), ponds.pond(pond).spillZ());
            outlets[pond] = exit >= 0 && channels.get(exit) && pondAt[exit] < 0 ? exit : -1;
        }
        return outlets;
    }

    private static boolean drains(DemGrid grid, Pond pond, float flow, int candidate, float bestFlow, int current) {
        if (current < 0 || flow > bestFlow) {
            return true;
        }
        if (flow < bestFlow) {
            return false;
        }
        long distance = spillDistance(grid, pond, candidate);
        long best = spillDistance(grid, pond, current);
        return distance < best || (distance == best && candidate < current);
    }

    private static long spillDistance(DemGrid grid, Pond pond, int cell) {
        long dx = grid.blockX(cell) - pond.spillX();
        long dz = grid.blockZ(cell) - pond.spillZ();
        return dx * dx + dz * dz;
    }

    private static int cellAt(DemGrid grid, int x, int z) {
        int i = Math.floorDiv(x - grid.originX() + (grid.cell() >> 1), grid.cell());
        int j = Math.floorDiv(z - grid.originZ() + (grid.cell() >> 1), grid.cell());
        return i < 0 || j < 0 || i >= grid.width() || j >= grid.depth() ? -1 : j * grid.width() + i;
    }

    static float[] distances(float[] xs, float[] zs) {
        float[] distance = new float[xs.length];
        for (int point = 1; point < xs.length; point++) {
            float dx = xs[point] - xs[point - 1];
            float dz = zs[point] - zs[point - 1];
            distance[point] = distance[point - 1] + (float) Math.sqrt(dx * dx + dz * dz);
        }
        return distance;
    }

    private static long id(long seed, long startSalt, long endSalt, DemGrid grid, ReachTracer.Chain chain) {
        long start = CellHash.mix(seed, startSalt, grid.blockX(chain.start()), grid.blockZ(chain.start()));
        return CellHash.mix(start, endSalt, grid.blockX(chain.last()), grid.blockZ(chain.last()));
    }

    private static void requireNetwork(DemGrid grid, int[] receivers, float[] accumulation, BitSet channels, boolean[] ocean) {
        int count = grid.width() * grid.depth();
        if (receivers.length != count || accumulation.length != count || channels.length() > count || ocean.length < count) {
            throw new IllegalArgumentException("Drainage network does not match the " + count + "-cell grid: receivers=" + receivers.length
                    + " accumulation=" + accumulation.length + " channels=" + channels.length() + " ocean=" + ocean.length);
        }
    }

    record Opening(float[] progress, float share) {
        static Opening closed(int count) {
            return new Opening(new float[count], 0f);
        }
    }
}
