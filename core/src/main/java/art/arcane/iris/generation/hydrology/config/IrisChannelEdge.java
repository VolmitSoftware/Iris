package art.arcane.iris.generation.hydrology.config;

import art.arcane.volmlib.util.documentation.Description;

@Description("How a channel finds the edge of its water.")
public enum IrisChannelEdge {
    @Description("The water fills a strip of the channel's half-width around its line, whatever the ground beside it does.")
    LINE,
    @Description("The water also spreads over the low ground beside the line, up to the contour spread, so the shoreline follows the land. The ground beyond is lowered toward the water and eased back into the natural slope.")
    CONTOUR
}
