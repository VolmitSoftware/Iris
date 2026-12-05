package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CoastalLand;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;

/** The planning window's land as grottos see it: coast distance per cell and the cells rivers, ponds and inlets keep. */
record GrottoView(CoastalLand land, float[] coast, boolean[] blocked) {
    DemGrid grid() {
        return land.grid();
    }

    HydrologySampleBuffer samples() {
        return land.samples();
    }
}
