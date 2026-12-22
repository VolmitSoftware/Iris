package art.arcane.iris.generation.image;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
@Description("Seeded image-map group with a square footprint around a local origin")
public class IrisLandmark {
    public static final int MIN_SPACING = 1;
    public static final int MAX_SPACING = 4096;
    public static final int MIN_ATTEMPTS = 1;
    public static final int MAX_ATTEMPTS = 64;
    public static final int MIN_RADIUS = 1;
    public static final int MAX_RADIUS_PER_SPACING = 8;
    public static final int MIN_PROBE_DEPTH = 0;
    public static final int MIN_PROBE_SLOPE = 0;

    @Required
    @FreeText
    @Description("Stable placement ID, unique within the dimension")
    private String id;
    @MinNumber(MIN_SPACING)
    @MaxNumber(MAX_SPACING)
    @Description("Side of each candidate grid cell in chunks")
    private int spacing = 32;
    @MinNumber(MIN_RADIUS)
    @Description("Inclusive footprint radius in blocks, at most half the cell width")
    private int radius = 32;
    @MinNumber(MIN_ATTEMPTS)
    @MaxNumber(MAX_ATTEMPTS)
    @Description("Number of candidate positions to try in each cell")
    private int attempts = 4;
    @ArrayType(type = IrisImageMapRotation.class)
    @Description("Allowed clockwise rotations. An empty list allows all four quarter turns.")
    private KList<IrisImageMapRotation> rotations = new KList<>();
    @ArrayType(type = Probe.class)
    @Description("Every probe must pass on the underlying terrain")
    private KList<Probe> probes = new KList<>();
    @Required
    @ArrayType(type = Variant.class)
    @Description("One weighted variant is chosen per cell")
    private KList<Variant> variants = new KList<>();

    @Data
    @Accessors(chain = true)
    @Description("A set of local image-map bindings and attached objects")
    public static class Variant {
        @MinNumber(Weighted.MIN_WEIGHT)
        @MaxNumber(Weighted.MAX_WEIGHT)
        @Description("Relative chance of choosing this variant")
        private int weight = 1;
        @Required
        @ArrayType(type = IrisImageMapBinding.class)
        @Description("Bindings use local X/Z. Mask keys belong to this variant.")
        private KList<IrisImageMapBinding> imageMaps = new KList<>();
        @ArrayType(type = IrisStaticObject.class)
        @Description("Object positions use local X/Z and world Y. The group rotates each position and object together.")
        private KList<IrisStaticObject> objects = new KList<>();
    }

    @Data
    @Accessors(chain = true)
    @Description("A local terrain test. Optional target elevation scores the fit at a footprint or rim point.")
    public static class Probe {
        @Description("Local X offset in blocks")
        private int x;
        @Description("Local Z offset in blocks")
        private int z;
        @Description("Lowest allowed ground elevation in world blocks")
        private int minY = Integer.MIN_VALUE;
        @Description("Highest allowed ground elevation in world blocks")
        private int maxY = Integer.MAX_VALUE;
        @Description("Preferred ground elevation in world blocks")
        private Integer targetY;
        @MinNumber(MIN_PROBE_DEPTH)
        @Description("Minimum depth below the dimension water line in blocks")
        private int minDepth;
        @MinNumber(MIN_PROBE_DEPTH)
        @Description("Maximum water depth in blocks. Zero requires exposed ground.")
        private int maxDepth = Integer.MAX_VALUE;
        @MinNumber(MIN_PROBE_SLOPE)
        @Description("Minimum rise per horizontal block")
        private double minSlope;
        @MinNumber(MIN_PROBE_SLOPE)
        @Description("Maximum rise per horizontal block")
        private double maxSlope = Double.MAX_VALUE;
        @ArrayType(type = String.class)
        @RegistryListResource(IrisBiome.class)
        @Description("Allowed underlying biome keys. Empty accepts any biome.")
        private KList<String> biomes = new KList<>();
    }
}
