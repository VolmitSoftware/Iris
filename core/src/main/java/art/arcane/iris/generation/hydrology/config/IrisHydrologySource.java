package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("How a channel begins at its source.")
@Data
public class IrisHydrologySource {
    @MinNumber(8)
    @MaxNumber(320)
    @Description("Blocks over which a channel grows to its full width after starting in a small spring pool. Above 24 it keeps growing past the places where smaller channels join it.")
    private int growth = 24;

    @MinNumber(0)
    @MaxNumber(320)
    @Description("Shortest channel in blocks, from its source to the edge of the channel it joins. Shorter ones are left out. 0 keeps every channel.")
    private int minLength = 0;
}
