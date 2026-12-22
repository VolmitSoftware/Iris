package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("How coordinates outside an image are resolved")
public enum IrisImageMapOutOfBounds {
    @Description("Use fallbackValue, or fallbackTarget on a color map.")
    FALLBACK,
    @Description("Use the closest edge pixel.")
    CLAMP,
    @Description("Tile the image.")
    REPEAT,
    @Description("Tile the image and flip every other copy.")
    MIRROR,
    @Description("Fail when a position outside the image is read.")
    ERROR
}
