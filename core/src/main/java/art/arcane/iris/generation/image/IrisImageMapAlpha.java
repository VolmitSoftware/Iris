package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("How alpha participates in decoded data")
public enum IrisImageMapAlpha {
    @Description("Ignore opacity.")
    IGNORE,
    @Description("Multiply values by opacity. On a color map, fully transparent pixels use fallbackTarget and partly transparent pixels are rejected.")
    MASK,
    @Description("Fully transparent pixels use fallbackValue, or fallbackTarget on a color map.")
    TRANSPARENT_IS_FALLBACK,
    @Description("Reject an image with any pixel that is not fully opaque.")
    ERROR
}
