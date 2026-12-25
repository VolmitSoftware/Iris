package art.arcane.iris.structure.placement;

import art.arcane.volmlib.util.documentation.Description;

@Description("Selects the height an Iris structure placement starts at.")
public enum IrisStructureAnchorMode {
    @Description("Start on the terrain surface, where it lies between minHeight and maxHeight.")
    SURFACE,

    @Description("Start underground, at a height between minHeight and maxHeight.")
    HEIGHT_BAND
}
