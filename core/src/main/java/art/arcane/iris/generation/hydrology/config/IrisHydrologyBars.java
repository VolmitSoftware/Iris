package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Gravel bars on the inner bank of bends. A bar slopes gently out of the water, painted with the bed blocks and rimmed with the shore blocks. Needs edge CONTOUR.")
@Data
public class IrisHydrologyBars {
    @Description("Lays bars on the inner bank of this tier's bends.")
    private boolean enabled = false;

    @MinNumber(1)
    @MaxNumber(32)
    @Description("Narrowest channel half-width in blocks that gets bars.")
    private double minHalfWidth = 4D;

    @MinNumber(0)
    @MaxNumber(0.8)
    @Description("How far into the channel a bar reaches on the sharpest bends, as a share of the half-width.")
    private double reach = 0.55D;
}
