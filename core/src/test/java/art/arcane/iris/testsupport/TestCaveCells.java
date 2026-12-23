package art.arcane.iris.testsupport;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;

public final class TestCaveCells {
    private TestCaveCells() {
    }

    /** A cell of any action, with a block where the action places one. */
    public static HydrologyCaveCell of(HydrologyCaveAction action, String fluidProfileKey) {
        return action.placesBlock()
                ? new HydrologyCaveCell(action, fluidProfileKey, new KeyedBlockState("minecraft:packed_ice"))
                : new HydrologyCaveCell(action, fluidProfileKey);
    }
}
