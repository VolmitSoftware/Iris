package art.arcane.iris.generation.procedural.part;

import art.arcane.volmlib.util.documentation.Description;

@Description("A block's position in the object before its materials are applied.")
public enum MaterialSite {
    @Description("Anywhere in the object.") ANY,
    @Description("Highest block of each column.") SKY,
    @Description("An open top with another block higher in the column.") SHELTER,
    @Description("At least one open side on each horizontal axis.") CORNER,
    @Description("On the lowest layer of the object.") BASE,
    @Description("Surrounded on all six faces.") BURIED
}
