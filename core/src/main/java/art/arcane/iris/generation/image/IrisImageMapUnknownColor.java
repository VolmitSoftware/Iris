package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("How a color absent from a color-map legend is handled")
public enum IrisImageMapUnknownColor {
    @Description("Reject the image.")
    ERROR,
    @Description("Use fallbackTarget.")
    FALLBACK,
    @Description("Give the pixel no target.")
    IGNORE
}
