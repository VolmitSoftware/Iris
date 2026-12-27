package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import art.arcane.iris.generation.hydrology.water.TidalPlanner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Plans the grottos of a window, and the dry tunnels that lead on from them. */
public final class WaterCavePlanner {
    private static final long SALT_LINK = 0x57434c494e4bL;

    private final HydrologySettings settings;
    private final HeightLattice fine;
    private final GrottoPlanner grottos;

    public WaterCavePlanner(HydrologySettings settings, HeightLattice fine, TidalPlanner tidal) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.fine = Objects.requireNonNull(fine, "fine");
        this.grottos = new GrottoPlanner(settings, fine, tidal);
    }

    /** @param arms the sea inlets of the window */
    public List<WaterCave> plan(WindowKey window, DemGrid natural, HydrologySampleBuffer samples, ShapedNetwork network, List<Reach> arms) {
        ClosedGround closed = fine.source().closed();
        List<WaterCave> caves = new ArrayList<>(grottos.plan(window, natural, samples, network, arms));
        caves.removeIf(cave -> cave.enters(closed));
        if (!caves.isEmpty() && !settings.underground().passages().isEmpty()) {
            List<Reach> water = new ArrayList<>(network.reaches());
            water.addAll(arms);
            TunnelFinder tunnels = new TunnelFinder(fine.source().passages(), new RockCover(natural, water, network.ponds()), settings.maxY());
            float chance = settings.underground().grottos().linkChance();
            for (int index = 0; index < caves.size(); index++) {
                WaterCave cave = caves.get(index);
                if (CellHash.unit(CellHash.mix(cave.id(), SALT_LINK, 0, 0)) < chance) {
                    WaterCave.Tunnel tunnel = tunnels.find(cave, caves);
                    WaterCave led = tunnel == null ? cave : cave.leadingOn(tunnel);
                    caves.set(index, led.enters(closed) ? cave : led);
                }
            }
        }
        for (WaterCave cave : caves) {
            requireWithinReach(window, cave);
        }
        caves.sort(Comparator.comparingLong(WaterCave::id));
        return List.copyOf(caves);
    }

    private static void requireWithinReach(WindowKey window, WaterCave cave) {
        int[] bounds = cave.bounds();
        if (bounds[0] < (window.wx() - 1) * WindowKey.SIZE || bounds[2] >= (window.wx() + 2) * WindowKey.SIZE
                || bounds[1] < (window.wz() - 1) * WindowKey.SIZE || bounds[3] >= (window.wz() + 2) * WindowKey.SIZE) {
            throw new IllegalStateException("Water cave " + cave.id() + " of window " + window + " reaches past the next window");
        }
    }
}
