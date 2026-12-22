package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("The generation input controlled by an image map")
public enum IrisImageMapApplication {
    @Description("Set the terrain height from a height map.")
    TERRAIN_HEIGHT,
    @Description("Choose the biome from the targets of a color map.")
    BIOME,
    @Description("Choose the region from the targets of a color map.")
    REGION,
    @Description("Choose the surface block from the targets of a color map.")
    SURFACE_BLOCK,
    @Description("Provide a mask that other bindings can use by its key.")
    MASK,
    @Description("Make the map available by its key without changing generation.")
    CUSTOM
}
