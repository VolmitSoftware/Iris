package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("The shape of a channel's bed under the water.")
@Data
public class IrisHydrologyBed {
    @Description("Cross-section of the bed.")
    private IrisBedShape shape = IrisBedShape.BOWL;

    @MinNumber(0)
    @MaxNumber(4)
    @Description("Extra unevenness of the bed in blocks, so the floor is not one smooth curve. The bed always stays at least one block under the water.")
    private double noise = 0D;
}
