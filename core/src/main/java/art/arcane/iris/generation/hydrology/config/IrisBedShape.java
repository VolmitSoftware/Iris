package art.arcane.iris.generation.hydrology.config;

import art.arcane.volmlib.util.documentation.Description;

@Description("The cross-section of a channel's bed.")
public enum IrisBedShape {
    @Description("One bowl across the whole width of the water, deepest at the middle as depthRatio sets.")
    BOWL,
    @Description("The bowl only across the contour core; the water that spreads beyond it is one block deep. Same as BOWL with edge LINE.")
    SHALLOW
}
