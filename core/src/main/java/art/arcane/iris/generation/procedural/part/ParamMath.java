package art.arcane.iris.generation.procedural.part;

public final class ParamMath {
    public static double combine(ParamOperation operation, double value, double b, double c,
                                 double low, double high, double roll) {
        return switch (operation) {
            case VALUE -> value;
            case ADD -> value + b;
            case SUBTRACT -> value - b;
            case MULTIPLY -> value * b;
            case DIVIDE -> b == 0.0 ? 0.0 : value / b;
            case MIN -> Math.min(value, b);
            case MAX -> Math.max(value, b);
            case CLAMP -> Math.max(Math.min(b, c), Math.min(Math.max(b, c), value));
            case BLEND -> value + (b - value) * Math.max(0.0, Math.min(1.0, c));
            case REMAP -> high == low ? b : b + (c - b) * ((value - low) / (high - low));
            case SWITCH -> value >= low ? b : c;
            case PICK -> roll < low ? value : roll < high ? b : c;
            case CURVE -> b;
            case TRIANGLE -> value + (b - value) * (roll < 0.5 ? Math.sqrt(roll * 0.5) : 1.0 - Math.sqrt((1.0 - roll) * 0.5));
        };
    }
}
