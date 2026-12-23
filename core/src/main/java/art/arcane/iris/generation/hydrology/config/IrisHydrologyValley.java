package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A valley around the channel: flat ground beside the water, then sides that rise into the natural land. It grows with the channel and narrows where the channel is steep. Replaces the tier's floodplain and the cut reach of contour. Needs edge CONTOUR.")
@Data
public class IrisHydrologyValley {
    @Description("Gives this tier's channels a valley.")
    private boolean enabled = false;

    @MinNumber(0)
    @MaxNumber(32)
    @Description("Blocks of flat ground beside the narrowest channel.")
    private double plain = 4D;

    @MinNumber(0)
    @MaxNumber(4)
    @Description("Blocks of flat ground added per block of half-width.")
    private double plainPerWidth = 1.2D;

    @MinNumber(0.05)
    @MaxNumber(2)
    @Description("Blocks the valley sides rise per block. Beside steep channels they are up to 3.5 times as steep.")
    private double slope = 0.24D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much the flat ground and the steepness of the sides change along the channel. 0 keeps one shape.")
    private double variation = 0.5D;

    @MinNumber(0.05)
    @MaxNumber(2)
    @Description("Blocks the ground falls per block where the land beside the channel lies below the water and is filled up to it.")
    private double outerSlope = 0.22D;

    @MinNumber(4)
    @MaxNumber(128)
    @Description("Blocks from the bed over which the valley eases back into the natural land.")
    private double reach = 30D;

    @MinNumber(0)
    @MaxNumber(8)
    @Description("Blocks added to reach per block of half-width. The valley reaches at most 128 blocks.")
    private double reachPerWidth = 4D;
}
