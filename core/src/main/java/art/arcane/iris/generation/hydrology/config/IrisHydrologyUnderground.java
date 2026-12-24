package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Sea inlets and grottos on the coast, and water below the surface: rivers that sink into caves, pools on cave floors and springs in cave walls.")
@Data
public class IrisHydrologyUnderground {
    @Description("Tidal arms of the sea that wind inland from low coasts at sea level.")
    private IrisSeaInlets seaInlets = new IrisSeaInlets();

    @Description("Sea caves: winding water passages at sea level that run from the sea into tall coastal rock.")
    private IrisGrottos grottos = new IrisGrottos();

    @Description("Side rivers that run into a cave and keep dropping underground.")
    private IrisSinkingRivers sinkingRivers = new IrisSinkingRivers();

    @RegistryListResource(IrisCave.class)
    @Description("Cave shape whose passages the dry tunnels of grottos and sinking rivers lead into. Name a shape that the dimension lists as a cave, otherwise the tunnels end in rock. Empty leaves both without a way on.")
    private String passages = "";

    @Description("Standing water on the floors of carved caves.")
    private IrisCavePools cavePools = new IrisCavePools();

    @Description("Seep points in cave walls with one source block that the game's fluid physics spreads.")
    private IrisCaveSprings caveSprings = new IrisCaveSprings();
}
