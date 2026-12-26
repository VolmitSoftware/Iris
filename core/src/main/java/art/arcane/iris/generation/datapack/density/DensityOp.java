package art.arcane.iris.generation.datapack.density;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** What a node of a density function does. The types that a file can name are written as the file does, in capitals. */
public enum DensityOp {
    CONSTANT, BLEND_ALPHA, BLEND_OFFSET, BEARDIFIER, NOISE, SHIFT, SHIFT_A, SHIFT_B, END_OUTER_ISLANDS, DISTANCE_TO_POINT, GRADIENT,
    OLD_BLENDED_NOISE,
    ABS, SQUARE, CUBE, SQRT, HALF_NEGATIVE, QUARTER_NEGATIVE, RECIPROCAL, NEGATE, SQUEEZE, LOG, SIGN,
    FLOOR, ROUND, CEIL, TRUNCATE,
    ADD, SUB, MUL, DIV, MIN, MAX, POW,
    SPLINE, LERP, CLAMP, RANGE_CHOICE, INTERVAL_SELECT, CACHE, BLEND_DENSITY, UPSCALE, SLICE, FIND_TOP_SURFACE, DOMAIN_WARP,
    /** Another file, by its id. */
    REFERENCE(false),
    /** A cache whose input is compiled, by its number. */
    CELL(false);

    private static final Map<String, DensityOp> BY_TYPE = byType();

    private final boolean type;

    DensityOp() {
        this(true);
    }

    DensityOp(boolean type) {
        this.type = type;
    }

    private static Map<String, DensityOp> byType() {
        Map<String, DensityOp> types = new HashMap<>();
        for (DensityOp op : values()) {
            if (op.type) {
                types.put("minecraft:" + op.name().toLowerCase(Locale.ROOT), op);
            }
        }
        return types;
    }

    /** Null when the game has no such type. */
    static DensityOp ofType(String id) {
        return BY_TYPE.get(id);
    }
}
