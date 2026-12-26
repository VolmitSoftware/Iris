package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.grid.CavePassages;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.HydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.land.LandPlan;

import java.util.Arrays;

/** Iris' ground beside land of other dimensions. The planner finds the land closed and never learns how it looks. */
public final class LandTerrainSource implements HydrologyTerrainSource {
    private final HydrologyTerrainSource iris;
    private final LandPlan plan;
    private final ClosedGround closed;
    private final int seaLevel;

    public LandTerrainSource(HydrologyTerrainSource iris, LandPlan plan, HydrologySettings settings) {
        this.iris = iris;
        this.plan = plan;
        this.closed = LandWall.of(plan, iris, settings);
        this.seaLevel = settings.seaLevel();
    }

    @Override
    public void sample(int[] xs, int[] zs, HydrologySampleBuffer out, boolean baseOnly) {
        int[] asked = new int[xs.length];
        int count = 0;
        for (int index = 0; index < xs.length; index++) {
            if (!closed.contains(xs[index], zs[index]) || plan.owner(xs[index], zs[index]) == LandPlan.IRIS) {
                asked[count++] = index;
            } else {
                out.height()[index] = seaLevel;
                out.wetness()[index] = 0f;
                out.climateZoned()[index] = false;
                out.fluidProfile()[index] = null;
            }
        }
        if (count == xs.length) {
            iris.sample(xs, zs, out, baseOnly);
        } else if (count > 0) {
            int[] places = Arrays.copyOf(asked, count);
            HydrologySampleBuffer samples = new HydrologySampleBuffer(count);
            iris.sample(Arrays.stream(places).map(place -> xs[place]).toArray(), Arrays.stream(places).map(place -> zs[place]).toArray(), samples, baseOnly);
            for (int index = 0; index < count; index++) {
                samples.copyTo(out, index, places[index]);
            }
        }
        for (int index = 0; index < xs.length; index++) {
            if (closed.contains(xs[index], zs[index])) {
                out.close(index);
            }
        }
    }

    @Override
    public int worldBottom() {
        return iris.worldBottom();
    }

    @Override
    public CavePassages passages() {
        return iris.passages();
    }

    @Override
    public ClosedGround closed() {
        return closed;
    }
}
