package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.function.Function;

/**
 * Leaves out rivers shorter than their tier allows. A river is measured whole, from its source to the edge of the channel it joins. One
 * that carries on past the known grid, leaves a pond or still takes in another river stays.
 */
final class ShortRivers {
    private final DemGrid grid;
    private final List<ReachTracer.Chain> chains;
    private final BitSet outlets;
    private final int[] downstream;
    private final float[] catchment;
    private final HydrologyTier[] tiers;
    private final int[] main;
    private final int[] feeders;

    private ShortRivers(DemGrid grid, List<ReachTracer.Chain> chains, float[] accumulation, BitSet outlets, Function<Float, HydrologyTier> tierFor) {
        this.grid = grid;
        this.chains = chains;
        this.outlets = outlets;
        this.downstream = ReachTracer.downstream(chains);
        this.catchment = new float[chains.size()];
        this.tiers = new HydrologyTier[chains.size()];
        this.main = new int[chains.size()];
        this.feeders = new int[chains.size()];
        for (int chain = 0; chain < tiers.length; chain++) {
            float[] along = ReachShaper.catchments(accumulation, chains.get(chain));
            catchment[chain] = along[along.length - 1];
            tiers[chain] = tierFor.apply(catchment[chain]);
        }
        Arrays.fill(main, -1);
        for (int feeder = 0; feeder < downstream.length; feeder++) {
            int receiver = downstream[feeder];
            if (receiver >= 0) {
                feeders[receiver]++;
                main[receiver] = main[receiver] < 0 || catchment[feeder] > catchment[main[receiver]] ? feeder : main[receiver];
            }
        }
    }

    static List<ReachTracer.Chain> without(DemGrid grid, List<ReachTracer.Chain> chains, float[] accumulation, BitSet outlets,
                                           Function<Float, HydrologyTier> tierFor) {
        ShortRivers rivers = new ShortRivers(grid, chains, accumulation, outlets, tierFor);
        boolean limited = Arrays.stream(rivers.tiers).anyMatch(tier -> tier.form().source().minLength() > 0);
        return limited ? rivers.kept() : chains;
    }

    private List<ReachTracer.Chain> kept() {
        BitSet dropped = new BitSet(chains.size());
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int chain = 0; chain < downstream.length; chain++) {
                if (!dropped.get(chain) && endsHere(chain) && tooShort(chain)) {
                    drop(chain, dropped);
                    changed = true;
                }
            }
        }
        List<ReachTracer.Chain> kept = new ArrayList<>(chains.size() - dropped.cardinality());
        for (int chain = 0; chain < downstream.length; chain++) {
            if (!dropped.get(chain)) {
                kept.add(chains.get(chain));
            }
        }
        return kept;
    }

    private boolean endsHere(int chain) {
        return chains.get(chain).end() != ReachTracer.End.EDGE && (downstream[chain] < 0 || main[downstream[chain]] != chain);
    }

    private boolean tooShort(int mouth) {
        double wanted = tiers[mouth].form().source().minLength();
        if (downstream[mouth] >= 0) {
            wanted += tiers[downstream[mouth]].halfWidth(catchment[downstream[mouth]]);
        }
        double length = 0D;
        for (int chain = mouth; chain >= 0; chain = main[chain]) {
            length += length(chains.get(chain).cells());
            boolean takesAnother = feeders[chain] > (main[chain] < 0 ? 0 : 1);
            if (length >= wanted || takesAnother || outlets.get(chains.get(chain).start())) {
                return false;
            }
        }
        return true;
    }

    private void drop(int mouth, BitSet dropped) {
        if (downstream[mouth] >= 0) {
            feeders[downstream[mouth]]--;
        }
        for (int chain = mouth; chain >= 0; chain = main[chain]) {
            dropped.set(chain);
        }
    }

    private double length(int[] cells) {
        double length = 0D;
        for (int cell = 1; cell < cells.length; cell++) {
            length += Math.hypot(grid.blockX(cells[cell]) - grid.blockX(cells[cell - 1]), grid.blockZ(cells[cell]) - grid.blockZ(cells[cell - 1]));
        }
        return length;
    }
}
