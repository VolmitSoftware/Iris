package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Groups of rocks at the water's edge, standing on the bed and half sunk into the bank. They gather along rough stretches of the channel, stay off the inside of bends and never close the channel. Painted with the rock blocks of the tier's materials. Needs edge CONTOUR.")
@Data
public class IrisHydrologyRocks {
    @Description("Places rock groups along this tier's channels.")
    private boolean enabled = false;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Chance of a rock group every 34 blocks along a rough stretch. A group is a big outcrop, a low ledge along the bank or a few loose stones.")
    private double density = 0.6D;

    @MinNumber(1)
    @MaxNumber(6)
    @Description("Size of the rocks in blocks. Loose stones stay well below it, the main rock of an outcrop is up to twice as large to each side.")
    private double size = 3D;
}
