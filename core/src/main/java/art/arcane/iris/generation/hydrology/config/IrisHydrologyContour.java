package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("How water spreads over the ground beside a channel with edge CONTOUR, and how far the ground beside it is lowered. Ignored with edge LINE.")
@Data
public class IrisHydrologyContour {
    @MinNumber(1)
    @MaxNumber(3)
    @Description("How far past the channel line the water may spread over low ground, as a multiple of the half-width.")
    private double spread = 1.35D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Slow swing of each shoreline in and out along the channel, as a share of the half-width.")
    private double wobble = 0.2D;

    @MinNumber(0)
    @MaxNumber(3)
    @Description("How broken the shoreline and the first blocks of bank are along rough stretches, in blocks. Calm stretches between them and the ground further away stay smooth.")
    private double roughness = 0D;

    @MinNumber(0)
    @MaxNumber(32)
    @Description("Blocks beside the spread over which the lowered ground eases back into the natural slope.")
    private double cutReach = 6D;

    @MinNumber(0)
    @MaxNumber(8)
    @Description("Blocks added to cutReach per block of half-width, so wide channels ease out further. The contour spread, the cut reach and the floodplain reach at most 64 blocks from the water.")
    private double cutReachPerWidth = 2.5D;
}
