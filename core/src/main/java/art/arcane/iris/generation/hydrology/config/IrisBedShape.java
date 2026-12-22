package art.arcane.iris.generation.hydrology.config;

import art.arcane.volmlib.util.documentation.Description;

@Description("The cross-section of a channel's bed.")
public enum IrisBedShape {
    @Description("One bowl across the whole width of the water, deepest at the middle as depthRatio sets.")
    BOWL,
    @Description("Shallow water along both banks that slopes down to the same depth at the middle.")
    SHALLOW
}
