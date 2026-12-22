package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("Clockwise image-map rotation around sourceOrigin")
public enum IrisImageMapRotation {
    @Description("No rotation.")
    DEG_0,
    @Description("A quarter turn clockwise.")
    DEG_90,
    @Description("A half turn.")
    DEG_180,
    @Description("Three quarter turns clockwise.")
    DEG_270
}
