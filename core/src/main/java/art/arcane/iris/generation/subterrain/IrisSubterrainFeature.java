package art.arcane.iris.generation.subterrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Data
@NoArgsConstructor
@Accessors(chain = true)
@Snippet("subterrain-feature")
@Description("Bounded, deterministic underground rooms, passages, retained fluids and formations.")
public class IrisSubterrainFeature {
    @FreeText
    @Description("Unique stable feature definition id. Placement is derived from this id and the world seed.")
    private String id = "";
    @Description("Enable this feature definition.")
    private boolean enabled = true;
    @Description("Deliberate underground geometry family.")
    private IrisSubterrainFamily family = IrisSubterrainFamily.CENOTE;
    @Description("Interior layout for GALLERY features.")
    private IrisGalleryLayout layout = IrisGalleryLayout.OPEN;
    @RegistryListResource(IrisBiome.class)
    @Description("Optional biome for the secondary passages and pockets of a gallery.")
    private String childBiome = "";
    @RegistryKey("block")
    @Description("Optional dry full block for the gallery's highlights, veins and retained formations.")
    private String accent = "";
    @Description("Grow inward-facing amethyst clusters on GEODE shells.")
    private boolean crystals = false;
    @RegistryListResource(IrisBiome.class)
    @Description("Biome that owns occupied cells in this feature. Solid rims and surrounding terrain retain their biome.")
    private String biome = "";
    @RegistryListResource(IrisRegion.class)
    @ArrayType(type = String.class)
    @Description("Allowed region keys at the feature placement center. Empty allows all regions.")
    private KList<String> allowedRegions = new KList<>();
    @Description("Inclusive absolute world Y bounds. The entire feature including seals must fit inside this band.")
    private IrisRange worldYRange = new IrisRange(-48, 48);
    @MinNumber(SubterrainPlanner.MIN_SPACING)
    @MaxNumber(SubterrainPlanner.MAX_SPACING)
    @Description("Placement grid spacing in blocks. Each grid cell supplies at most one seed-derived candidate.")
    private int spacing = 512;
    @MinNumber(SubterrainPlanner.MIN_PROBABILITY)
    @MaxNumber(SubterrainPlanner.MAX_PROBABILITY)
    @Description("Probability that each placement grid cell contains this feature.")
    private double probability = 0.35;
    @MinNumber(SubterrainPlanner.MIN_LENGTH)
    @MaxNumber(SubterrainPlanner.MAX_LENGTH)
    @Description("Passage or fault length in blocks. Tectonic faults require at least 200 blocks.")
    private int length = 256;
    @MinNumber(SubterrainPlanner.MIN_RADIUS)
    @MaxNumber(SubterrainPlanner.MAX_RADIUS)
    @Description("Cenote horizontal radius, or half-width of faults, tubes and terraces.")
    private int radius = 32;
    @MinNumber(SubterrainPlanner.MIN_HEIGHT)
    @MaxNumber(SubterrainPlanner.MAX_HEIGHT)
    @Description("Main room height in blocks.")
    private int height = 32;
    @MinNumber(SubterrainPlanner.MIN_SHAPE_WARP)
    @MaxNumber(SubterrainPlanner.MAX_SHAPE_WARP)
    @Description("Seeded erosion and shape distortion strength for lobed basins, winding passages, uneven banks and irregular vaults.")
    private double shapeWarp = 0;
    @Description("Retained fluid. When omitted, lava tubes use LAVA and cenotes and terraces use WATER. Faults remain dry.")
    private IrisSubterrainFluid fluid;
    @MinNumber(SubterrainPlanner.MIN_FLUID_DEPTH)
    @MaxNumber(SubterrainPlanner.MAX_FLUID_DEPTH)
    @Description("Depth of retained water or lava above the basin floor. Faults remain dry.")
    private int fluidDepth = 4;
    @MinNumber(SubterrainPlanner.MIN_CHIMNEY_HEIGHT)
    @MaxNumber(SubterrainPlanner.MAX_CHIMNEY_HEIGHT)
    @Description("Height of connected lava-tube hornito shafts above the tube vault.")
    private int chimneyHeight = 16;
    @MinNumber(SubterrainPlanner.MIN_TERRACES)
    @MaxNumber(SubterrainPlanner.MAX_TERRACES)
    @Description("Number of stepped travertine basins.")
    private int terraceCount = 6;
    @MinNumber(SubterrainPlanner.MIN_PILLAR_SPACING)
    @MaxNumber(SubterrainPlanner.MAX_PILLAR_SPACING)
    @Description("Grid distance between continuous floor-to-ceiling pillars. Zero disables pillars.")
    private int pillarSpacing = 24;
    @MinNumber(SubterrainPlanner.MIN_FORMATION_FRACTION)
    @MaxNumber(SubterrainPlanner.MAX_FORMATION_FRACTION)
    @Description("Fraction of available vault height occupied by each stalactite or stalagmite. Zero disables formations.")
    private double formationFraction = 0.15;
    @RegistryKey("block")
    @Description("Block state used for seals, pillars, rims, walkways and formations.")
    private String solid = "minecraft:stone";
    @Description("Priority between authored features. Higher values win; stable feature ids break ties.")
    private int priority = 0;
}
