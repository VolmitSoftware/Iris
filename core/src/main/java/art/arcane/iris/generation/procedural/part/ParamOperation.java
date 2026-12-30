package art.arcane.iris.generation.procedural.part;

import art.arcane.volmlib.util.documentation.Description;

@Description("How to combine a value with the other inputs. Each input can refer to an earlier param.")
public enum ParamOperation {
    @Description("Use the value itself.") VALUE,
    @Description("Add B to the value.") ADD,
    @Description("Subtract B from the value.") SUBTRACT,
    @Description("Multiply the value by B.") MULTIPLY,
    @Description("Divide the value by B. Zero gives zero.") DIVIDE,
    @Description("Keep the smaller of the value and B.") MIN,
    @Description("Keep the larger of the value and B.") MAX,
    @Description("Keep the value between B and C.") CLAMP,
    @Description("Blend the value into B by C, from zero to one.") BLEND,
    @Description("Map the interval from Low to High onto the interval from B to C.") REMAP,
    @Description("Use B when the value is at least Low, otherwise C.") SWITCH,
    @Description("Pick the value, B or C using Low and High as cumulative probabilities.") PICK,
    @Description("Sample the curve in B at the value, from zero to one.") CURVE,
    @Description("Roll between the value and B with a preference for the middle.") TRIANGLE
}
