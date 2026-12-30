package art.arcane.iris.generation.procedural.part;

import art.arcane.volmlib.util.documentation.Description;

@Description("Combine the main value with other inputs, or draw a weighted outcome.")
public final class ProceduralFormula {
    @Description("When off, pass the main value through without the operation.")
    private boolean enabled = true;

    @Description("Calculation to make with the value, B and C.")
    private ParamOperation operation = ParamOperation.VALUE;

    @Description("Second input, or the curve to sample for Curve.")
    private ProceduralValue b = ProceduralValue.constant(1);

    @Description("Third input, such as the mix for Blend or the last choice for Pick.")
    private ProceduralValue c = ProceduralValue.constant(2);

    @Description("Start of the input interval, switch threshold or end of the first probability share.")
    private double low = 0.2;

    @Description("End of the input interval or end of the second probability share.")
    private double high = 0.75;

    @Description("Change this number to reroll this param independently of the others.")
    private int salt = 0;

    public boolean enabled() { return enabled; }
    public ParamOperation operation() { return operation; }
    public ProceduralValue b() { return b; }
    public ProceduralValue c() { return c; }
    public int salt() { return salt; }

    public boolean valid() {
        return operation != null && b != null && c != null &&
                (operation != ParamOperation.PICK || low >= 0 && low <= high && high <= 1);
    }

    double apply(double value, double second, double third, double roll) {
        double answer = ParamMath.combine(operation, value, second, third, low, high, roll);
        if (!Double.isFinite(answer)) throw new IllegalArgumentException("Non-finite param result");
        return answer;
    }
}
