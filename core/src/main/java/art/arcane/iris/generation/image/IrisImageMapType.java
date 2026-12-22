package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("How Iris decodes each source pixel")
public enum IrisImageMapType {
    @Description("Brightness is the height, from black at minimumHeight to white at maximumHeight. Needs a grayscale PNG with 8 or 16 bits.")
    GRAYSCALE_HEIGHT,
    @Description("Red, green and blue form one 24-bit height with red as the highest byte. Needs an RGB or RGBA PNG with 8 bits per channel.")
    RGB_HEIGHT,
    @Description("Each color selects its target from colors. Needs an RGB or RGBA PNG with 8 bits per channel.")
    COLOR_MAP,
    @Description("Brightness becomes 0 or 1 at threshold, or a ramp when falloff is above 0. Needs a grayscale PNG with 8 or 16 bits.")
    BINARY_MASK,
    @Description("Brightness is the weight, from 0 for black to 1 for white. Needs a grayscale PNG with 8 or 16 bits.")
    GRAYSCALE_MASK,
    @Description("Opacity is the weight, from 0 for transparent to 1 for opaque. Needs an RGBA PNG with 8 bits per channel and alpha set to IGNORE.")
    ALPHA_MASK
}
