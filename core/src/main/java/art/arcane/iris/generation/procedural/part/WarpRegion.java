package art.arcane.iris.generation.procedural.part;

import art.arcane.volmlib.util.documentation.Description;

@Description("Select blocks on the shape as it enters this operation.")
public enum WarpRegion {
    @Description("Every block.") ALL,
    @Description("Blocks with a face open to air.") SURFACE,
    @Description("Blocks exposed on at least two axes.") EDGES,
    @Description("Blocks exposed on all three axes.") CORNERS,
    @Description("Blocks open to the sky or an empty space above.") TOP,
    @Description("Blocks with space underneath.") BOTTOM,
    @Description("Blocks surrounded on all six sides.") INTERIOR,
    @Description("Only the face-connected piece touching the pivot.") CONNECTED,
    @Description("Blocks inside the sphere around the pivot.") SPHERE
}
