package art.arcane.iris.generation.procedural.part;

import art.arcane.volmlib.util.documentation.Description;

@Description("An operation on the blocks grown so far. The origin and vertical axis belong to the object.")
public enum WarpMode {
    @Description("Moves whole rows and columns with a noise field.") NOISE,
    @Description("Bows the object toward X with a quadratic profile.") BEND,
    @Description("Turns successive layers about the vertical axis in degrees.") TWIST,
    @Description("Slides each layer toward X in proportion to its height.") SHEAR,
    @Description("Pulls the sides inward by a percentage of their radius at the top.") TAPER,
    @Description("Pushes the sides outward, most at the middle of the rise.") INFLATE,
    @Description("Moves horizontal slices apart vertically.") EXPLODE,
    @Description("Drops each selected block onto the support below it, stopping at Pivot Y or after Amount blocks.") COLLAPSE,
    @Description("Breaks the shape into chunks and pushes them away from the pivot.") FRACTURE,
    @Description("Pulls blocks toward the pivot within the given reach.") ATTRACT,
    @Description("Pushes blocks away from the pivot within the given reach.") REPEL,
    @Description("Moves a local control point in X, Y and Z with a soft falloff.") LATTICE,
    @Description("Leaves a shell as thick as the amount.") HOLLOW,
    @Description("Removes exposed layers from all sides.") INSET,
    @Description("Cuts away exposed edges and corners.") BEVEL,
    @Description("Wears away exposed blocks above the noise threshold.") ERODE,
    @Description("Extends selected blocks upward or downward by the amount.") EXTRUDE,
    @Description("Fills the reflected half across the pivot on X.") MIRROR,
    @Description("Repeats selected blocks at intervals along X.") REPEAT,
    @Description("Opens seams between tiles in the horizontal plane.") SUBDIVIDE
}
