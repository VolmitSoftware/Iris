package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Snippet;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("terrain-3d")
@Accessors(chain = true)
@NoArgsConstructor
@Data
@Description("Volumetric surface terrain that adds projecting rock and removes undercuts and fissures around the biome's height generators.")
public class IrisTerrain3D {
    public static final double MIN_AMPLITUDE = 0D;
    public static final double MAX_AMPLITUDE = 128D;
    public static final double MIN_FEATURE_SCALE = 8D;
    public static final double MAX_FEATURE_SCALE = 4096D;
    public static final double MIN_CRACK_DEPTH = 0D;
    public static final double MAX_CRACK_DEPTH = 128D;
    public static final double MIN_CRACK_WIDTH = 0.25D;
    public static final double MAX_CRACK_WIDTH = 64D;
    public static final double MIN_SLOPE = 0D;
    public static final double MAX_SLOPE = 16D;
    public static final double MIN_SLOPE_FADE = 0.001D;
    public static final double MAX_SLOPE_FADE = 16D;
    public static final double MIN_FLUID_CLEARANCE = 0D;
    public static final double MAX_FLUID_CLEARANCE = 128D;
    public static final double MIN_FLUID_FADE = 1D;
    public static final double MAX_FLUID_FADE = 128D;

    @Description("Enable this biome's volumetric terrain profile.")
    private boolean enabled = true;

    @Description("Seed offset for the surface density and fissure fields.")
    private long seed = 0;

    @MinNumber(MIN_AMPLITUDE)
    @MaxNumber(MAX_AMPLITUDE)
    @Description("Maximum positive or negative surface density displacement in blocks.")
    private double amplitude = 32;

    @MinNumber(MIN_FEATURE_SCALE)
    @MaxNumber(MAX_FEATURE_SCALE)
    @Description("Horizontal feature size in blocks for a density style with its default zoom.")
    private double horizontalScale = 96;

    @MinNumber(MIN_FEATURE_SCALE)
    @MaxNumber(MAX_FEATURE_SCALE)
    @Description("Vertical feature size in blocks. Shorter scales relative to amplitude permit overlapping ledges and overhangs.")
    private double verticalScale = 24;

    @Description("Signed three-dimensional noise that displaces terrain density. Style zoom multiplies the configured feature sizes.")
    private IrisGeneratorStyle densityStyle = new IrisGeneratorStyle(NoiseStyle.SIMPLEX);

    @MinNumber(MIN_CRACK_DEPTH)
    @MaxNumber(MAX_CRACK_DEPTH)
    @Description("Maximum additional fissure depth in blocks. Zero disables fissures.")
    private double crackDepth = 0;

    @MinNumber(MIN_CRACK_WIDTH)
    @MaxNumber(MAX_CRACK_WIDTH)
    @Description("Approximate fissure half-width in blocks around the fissure field's zero crossings.")
    private double crackWidth = 4;

    @MinNumber(MIN_FEATURE_SCALE)
    @MaxNumber(MAX_FEATURE_SCALE)
    @Description("Horizontal fissure feature size in blocks. Fissures use four times this vertical scale.")
    private double crackScale = 96;

    @Description("Noise whose zero crossings define tall narrow fissures.")
    private IrisGeneratorStyle crackStyle = new IrisGeneratorStyle(NoiseStyle.SIMPLEX);

    @MinNumber(MIN_SLOPE)
    @MaxNumber(MAX_SLOPE)
    @Description("Minimum original terrain slope, measured as rise divided by horizontal distance, before shaping starts. Zero disables slope gating.")
    private double minimumSlope = 0.15;

    @MinNumber(MIN_SLOPE_FADE)
    @MaxNumber(MAX_SLOPE_FADE)
    @Description("Slope interval above minimumSlope over which shaping reaches full strength.")
    private double slopeFade = 0.35;

    @MinNumber(MIN_FLUID_CLEARANCE)
    @MaxNumber(MAX_FLUID_CLEARANCE)
    @Description("Height above the dimension fluid level below which terrain remains solid and unchanged.")
    private double fluidClearance = 8;

    @MinNumber(MIN_FLUID_FADE)
    @MaxNumber(MAX_FLUID_FADE)
    @Description("Vertical distance over which shaping grows from zero above the fluid clearance.")
    private double fluidFade = 24;

    public void validate() {
        requireRange("amplitude", amplitude, MIN_AMPLITUDE, MAX_AMPLITUDE);
        requireRange("horizontalScale", horizontalScale, MIN_FEATURE_SCALE, MAX_FEATURE_SCALE);
        requireRange("verticalScale", verticalScale, MIN_FEATURE_SCALE, MAX_FEATURE_SCALE);
        requireRange("crackDepth", crackDepth, MIN_CRACK_DEPTH, MAX_CRACK_DEPTH);
        requireRange("crackWidth", crackWidth, MIN_CRACK_WIDTH, MAX_CRACK_WIDTH);
        requireRange("crackScale", crackScale, MIN_FEATURE_SCALE, MAX_FEATURE_SCALE);
        requireRange("minimumSlope", minimumSlope, MIN_SLOPE, MAX_SLOPE);
        requireRange("slopeFade", slopeFade, MIN_SLOPE_FADE, MAX_SLOPE_FADE);
        requireRange("fluidClearance", fluidClearance, MIN_FLUID_CLEARANCE, MAX_FLUID_CLEARANCE);
        requireRange("fluidFade", fluidFade, MIN_FLUID_FADE, MAX_FLUID_FADE);
        if (densityStyle == null || crackStyle == null) {
            throw new IllegalArgumentException("terrain3D densityStyle and crackStyle must be style objects or snippets");
        }
        validateStyle(densityStyle, "densityStyle", 0);
        validateStyle(crackStyle, "crackStyle", 0);
    }

    private static void validateStyle(IrisGeneratorStyle style, String path, int depth) {
        if (depth > IrisGeneratorStyle.MAX_FRACTURE_DEPTH || style.getStyle() == null) {
            throw new IllegalArgumentException("terrain3D." + path + " must use a known style with at most "
                    + IrisGeneratorStyle.MAX_FRACTURE_DEPTH + " nested fractures");
        }
        requireRange(path + ".zoom", style.getZoom(), IrisGeneratorStyle.MIN_SCALE, Double.MAX_VALUE);
        requireRange(path + ".cellularFrequency", style.getCellularFrequency(), IrisGeneratorStyle.MIN_CELLULAR_FREQUENCY, Double.MAX_VALUE);
        requireRange(path + ".cellularZoom", style.getCellularZoom(), IrisGeneratorStyle.MIN_SCALE, Double.MAX_VALUE);
        requireRange(path + ".multiplier", style.getMultiplier(), IrisGeneratorStyle.MIN_SCALE, Double.MAX_VALUE);
        requireRange(path + ".exponent", style.getExponent(), IrisGeneratorStyle.MIN_EXPONENT, IrisGeneratorStyle.MAX_EXPONENT);
        requireRange(path + ".octaves", style.getOctaves(), IrisGeneratorStyle.MIN_OCTAVES, IrisGeneratorStyle.MAX_OCTAVES);
        requireRange(path + ".cacheSize", style.getCacheSize(), IrisGeneratorStyle.MIN_CACHE_SIZE, IrisGeneratorStyle.MAX_CACHE_SIZE);
        if (style.getFracture() != null) {
            validateStyle(style.getFracture(), path + ".fracture", depth + 1);
        }
    }

    private static void requireRange(String name, double value, double minimum, double maximum) {
        if (!Double.isFinite(value) || value < minimum || value > maximum) {
            throw new IllegalArgumentException("terrain3D." + name + " must be finite and between "
                    + minimum + " and " + maximum);
        }
    }
}
