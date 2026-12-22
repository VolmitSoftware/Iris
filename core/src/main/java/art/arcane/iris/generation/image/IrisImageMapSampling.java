package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("The filter used between source pixels")
public enum IrisImageMapSampling {
    @Description("Use the pixel under the position without blending. Color maps and binary masks require it.")
    NEAREST,
    @Description("Blend the four surrounding pixels.")
    BILINEAR,
    @Description("Blend the sixteen surrounding pixels along a smooth curve.")
    BICUBIC
}
