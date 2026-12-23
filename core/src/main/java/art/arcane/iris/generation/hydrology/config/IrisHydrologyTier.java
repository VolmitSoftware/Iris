package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("One size class of flowing water. Its width grows with the square root of the catchment, and it chooses the channel's banks, steps and materials.")
@Data
public class IrisHydrologyTier {
    @Required
    @StringOptions(value = {"stream", "river", "major", "major_river"}, open = true)
    @Description("Channel type of this tier for locate, maps and history: stream, river or major (also major_river). Any other name takes the type of its rank by minCatchment instead: the lowest tier is a stream, the highest a major river and any between are rivers. Configuration error messages also use the name.")
    private String name = "stream";

    @MinNumber(0)
    @MaxNumber(1073741824)
    @Description("Upstream catchment in square blocks a channel needs to belong to this tier.")
    private double minCatchment = 1500D;

    @ArrayType(type = Double.class, min = 2)
    @Description("Smallest and largest half-width of the water surface in blocks, written as [min, max]. The largest is at most 64. With riverbed enabled it is the half-width of the whole bed.")
    private KList<Double> halfWidth = new KList<>(0.5D, 2D);

    @MinNumber(0)
    @MaxNumber(16)
    @Description("How fast the half-width grows from its smallest value, per unit of the square root of catchment divided by 2500.")
    private double widthFactor = 1D;

    @MinNumber(0.05)
    @MaxNumber(2)
    @Description("Water depth at the middle of the channel as a fraction of the half-width. Every channel is at least one block deep.")
    private double depthRatio = 0.4D;

    @MinNumber(0)
    @MaxNumber(16)
    @Description("Blocks the water surface sits below the ground it flows through.")
    private int inset = 1;

    @Description("Groups the drops of a run into step-pools: the drops within 2.5 to 5 channel widths, from 6 to 32 blocks, join into one step. A step that starts with a cascade is at most waterfallMinDrop plus 2 blocks, and that limit ends the group early on steep ground. A step that starts with a waterfall is that waterfall plus the small drops it gathers below it. When false, drops are spread into a gentler slope where the terrain allows, including the step where a channel joins lower water; drops that cannot be spread, such as a junction right below a pond outlet, stay as small cascades below the waterfall minimum.")
    private boolean cascades = true;

    @MinNumber(2)
    @MaxNumber(64)
    @Description("Smallest drop in blocks that becomes a waterfall.")
    private int waterfallMinDrop = 6;

    @MinNumber(1)
    @MaxNumber(2)
    @Description("Smallest step in blocks between this tier's water surfaces. 2 keeps channel surfaces on every second height above the sea. 1 lets a channel fall one block at a time and works best with cascades false, which spreads drops into a gentle slope. Where a one-block step runs diagonally, a dry sill of bed blocks holds the upper water, since Minecraft would otherwise turn the water at its inner corners into sources and lift the pool below. Falls and plunge pools are unchanged. Ponds and lakes always use 2. A tier cannot use a larger step than the next larger tier.")
    private int stepHeight = 2;

    @MinNumber(0)
    @MaxNumber(64)
    @Description("Width in blocks of the band beside the water where the ground is reshaped into banks. 0 leaves the ground beside the channel as it is.")
    private int bankBand = 0;

    @Description("Shape of the banks inside the bank band.")
    private IrisBankStyle bankStyle = IrisBankStyle.SMOOTH;

    @MinNumber(0)
    @MaxNumber(0.6)
    @Description("How much the half-width swings along the channel, as a share of it: narrow runs and wide pools every 50 to 150 blocks. 0 keeps the width the catchment gives.")
    private double widthVariation = 0D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How different the two banks of a bend are. The outside of a bend gets a steeper bank and the deepest water, the inside a gentler bank, shallow water and a wider floodplain. 0 makes both banks alike.")
    private double bendAsymmetry = 0D;

    @MinNumber(0)
    @MaxNumber(32)
    @Description("Width in blocks of the flat ground one block above the water between the channel and its bank band. bendAsymmetry widens it on the inside of bends and narrows it on the outside. The bank band, the floodplain and their widening on bends together reach at most 64 blocks. 0 means no floodplain.")
    private int floodplain = 0;

    @Description("How the channel finds the edge of its water. LINE keeps the half-width strip, CONTOUR lets the water spread over low ground beside it so the shoreline follows the land. With CONTOUR the ground beside the water is shaped by contour, not by bankBand and bankStyle.")
    private IrisChannelEdge edge = IrisChannelEdge.LINE;

    @Description("How far the water spreads and the ground is lowered beside a channel with edge CONTOUR.")
    private IrisHydrologyContour contour = new IrisHydrologyContour();

    @Description("The shape of the bed under the water.")
    private IrisHydrologyBed bed = new IrisHydrologyBed();

    @Description("Paints the ground this tier's channels cut away with the layers the uncut slope would have had, so a lowered bank keeps its grass instead of turning to the steep-slope layers the cut exposes.")
    private boolean coverCuts = false;

    @Description("Floods ground one block wide that stands between two sides of the same water beside this tier's channels, so a ragged shore leaves no lone pillars.")
    private boolean cleanShores = false;

    @Description("Gravel bars on the inner bank of bends. Needs edge CONTOUR.")
    private IrisHydrologyBars bars = new IrisHydrologyBars();

    @Description("A wide dry bed with narrower water and side arms winding through it. Needs edge CONTOUR.")
    private IrisHydrologyRiverbed riverbed = new IrisHydrologyRiverbed();

    @Description("Rock groups at the water's edge. Needs edge CONTOUR.")
    private IrisHydrologyRocks rocks = new IrisHydrologyRocks();

    @Description("Waterfalls that break over rough rock instead of dropping in one flat sheet. Needs edge CONTOUR.")
    private IrisHydrologyFalls falls = new IrisHydrologyFalls();

    @Description("A wide valley around the channel. Needs edge CONTOUR.")
    private IrisHydrologyValley valley = new IrisHydrologyValley();

    @Description("How the channel begins at its source.")
    private IrisHydrologySource source = new IrisHydrologySource();

    @Description("How the channel bends along its course.")
    private IrisHydrologyMeander meander = new IrisHydrologyMeander();

    @Description("How the channel widens into an estuary where it reaches the sea.")
    private IrisHydrologyEstuary estuary = new IrisHydrologyEstuary();

    @Description("How the estuary splits into delta channels across low coastal ground.")
    private IrisHydrologyDelta delta = new IrisHydrologyDelta();

    @Description("Blocks painted on the bed, shore and banks of this tier.")
    private IrisHydrologyMaterials materials = new IrisHydrologyMaterials();

    @ArrayType(type = IrisDecorator.class)
    @Description("Plants for this tier's channels, written like biome decorators. partOf chooses where each one grows: SEA_FLOOR on the bed under water (seagrass, kelp, coral; never taller than the water depth minus one, and only where the water is at least two blocks deep), SEA_SURFACE on still water (lily pads; never on falls, cascades or flowing water) and SHORE_LINE on the dry banks and shore beside the water (reeds, sugar cane, ferns). Nothing grows in lava. Empty by default.")
    private KList<IrisDecorator> decorators = new KList<>();

    @Required
    @LocalReference("hydrology.fluids[].name")
    @Description("Name of the fluid profile that fills this tier's channels.")
    private String fluid = "water";
}
