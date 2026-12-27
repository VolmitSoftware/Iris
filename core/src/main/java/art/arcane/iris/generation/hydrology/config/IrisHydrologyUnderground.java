package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Sea inlets and grottos on the coast, pools on cave floors, springs in cave walls and lava in deep caves.")
@Data
public class IrisHydrologyUnderground {
    @Description("Tidal arms of the sea that wind inland from low coasts at sea level.")
    private IrisSeaInlets seaInlets = new IrisSeaInlets();

    @Description("Sea caves: winding water passages at sea level that run from the sea into tall coastal rock.")
    private IrisGrottos grottos = new IrisGrottos();

    @RegistryListResource(IrisCave.class)
    @Description("Cave shape whose passages the dry tunnels of grottos lead into. Name a shape that the dimension lists as a cave, otherwise the tunnels end in rock. Empty leaves grottos without a way on.")
    private String passages = "";

    @Description("Standing water on the floors of carved caves.")
    private IrisCavePools cavePools = new IrisCavePools();

    @Description("Seep points in cave walls with one source block that the game's fluid physics spreads.")
    private IrisCaveSprings caveSprings = new IrisCaveSprings();

    @Description("Lava deep under the ground: lakes in carved caves, streams that run down the cave floor into them and falls out of cracks in the walls.")
    private IrisLavaCaves lavaCaves = new IrisLavaCaves();
}
