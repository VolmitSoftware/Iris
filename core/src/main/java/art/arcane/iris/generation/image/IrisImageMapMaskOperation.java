package art.arcane.iris.generation.image;

import art.arcane.volmlib.util.documentation.Description;

@Description("How a referenced mask combines with masks before it")
public enum IrisImageMapMaskOperation {
    @Description("Multiply the combined weight by this mask.")
    MULTIPLY,
    @Description("Keep the lower of the combined weight and this mask.")
    MINIMUM,
    @Description("Keep the higher of the combined weight and this mask.")
    MAXIMUM,
    @Description("Add this mask to the combined weight, up to 1.")
    ADD,
    @Description("Subtract this mask from the combined weight, down to 0.")
    SUBTRACT
}
