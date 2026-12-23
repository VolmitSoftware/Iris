package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("The cave pools of this cave biome, region or dimension. Every value left unset is inherited on its own: from the region, then from the dimension's hydrologyPolicy, then from hydrology.underground.cavePools. The biome at the pool's own floor decides, so a pool that spreads into the next biome keeps one look; only plants ask each column for its own biome. A named cave that sets a biome takes these values from that biome. Does nothing where hydrology.underground.cavePools is off.")
@Data
public class IrisCavePoolPolicy {
    public static final int MIN_DENSITY = 0;
    public static final int MAX_DENSITY = 8;
    public static final int MAX_DEPTH = 16;
    public static final int MIN_CUT = 0;
    public static final int MAX_CUT = 4;
    public static final int MIN_STEPS = 1;
    public static final int MAX_STEPS = 8;
    public static final int MIN_RIM_WIDTH = 1;
    public static final int MAX_RIM_WIDTH = 6;
    public static final int MIN_COVER = 0;
    public static final int MAX_COVER = 1;

    @MinNumber(MIN_DENSITY)
    @MaxNumber(MAX_DENSITY)
    @Description("Candidate pool sites per chunk on every cave floor in this area, before hydrology.density thins them. 0 leaves this area without pools.")
    private Double density = null;

    @MinNumber(HydrologySettings.MIN_CAVE_POOL_CHANCE)
    @MaxNumber(HydrologySettings.MAX_CAVE_POOL_CHANCE)
    @Description("Chance per pool site to cut a shallow stream along the cave floor instead of a pool. 0 keeps every site a pool.")
    private Double streamChance = null;

    @MinNumber(1)
    @MaxNumber(HydrologySettings.MAX_CAVE_POOL_AREA)
    @Description("Smallest pool surface in square blocks. With steps it counts all pools of the flight together.")
    private Integer minArea = null;

    @MinNumber(1)
    @MaxNumber(HydrologySettings.MAX_CAVE_POOL_AREA)
    @Description("Largest pool surface in square blocks. With steps it holds for each pool of the flight.")
    private Integer maxArea = null;

    @MinNumber(HydrologySettings.MIN_CAVE_POOL_DEPTH)
    @MaxNumber(MAX_DEPTH)
    @Description("Deepest pool in blocks.")
    private Integer maxDepth = null;

    @ArrayType(type = Integer.class, min = 2)
    @Description("Half-size in blocks of the square a pool may spread over, written as [min, max] within 1..22 and drawn per site. 22 makes the largest pool 45 blocks across: with its walls that fills the three by three chunks a pool may write to.")
    private KList<Integer> radius = null;

    @ArrayType(type = Integer.class, min = 2)
    @Description("Blocks the pool surface sits below the highest level the cave holds, written as [min, max]. The max must stay below maxDepth.")
    private KList<Integer> freeboard = null;

    @MinNumber(MIN_CUT)
    @MaxNumber(MAX_CUT)
    @Description("Blocks of cave floor a pool may cut away to spread. 0 only fills the dips the cave already has, which are rarely wider than a dozen blocks. 1 sinks the pool into level floor, and higher values also level the slopes around it, which is how a lake 40 blocks across fits on an uneven cave floor. Left unset everywhere it is 0.")
    private Integer cut = null;

    @MinNumber(MIN_STEPS)
    @MaxNumber(MAX_STEPS)
    @Description("Pools in one flight. Each stands cut blocks above the one before, up the slope of the cave floor, with a lip of floor between them. Needs a cut of 1 or more, and a flight ends early where the floor stops rising. Left unset everywhere it is 1.")
    private Integer steps = null;

    @Description("Solid blocks under the water and on its sides, such as sulfur or blue ice. Unset keeps the floor the cave biome gives it.")
    private IrisMaterialPalette bed = null;

    @Description("Solid blocks on the shore around the pool, at the height of its surface. Unset leaves the shore alone.")
    private IrisMaterialPalette rim = null;

    @MinNumber(MIN_RIM_WIDTH)
    @MaxNumber(MAX_RIM_WIDTH)
    @Description("Width of the rim in blocks. Its outer edge wavers. Left unset everywhere it is 1.")
    private Integer rimWidth = null;

    @Description("Solid blocks that cap the pool, such as brittle ice. They take the place of the top block of fluid, so there is always fluid or bed right under them. Unset leaves the pool open.")
    private IrisMaterialPalette crust = null;

    @MinNumber(MIN_COVER)
    @MaxNumber(MAX_COVER)
    @Description("Share of the pool the crust covers. Below 1 it leaves rounded open patches. Left unset everywhere it is 1.")
    private Double crustCover = null;

    @ArrayType(type = IrisDecorator.class)
    @Description("Plants for the cave pools here, written like the tier and pond decorators: partOf SEA_FLOOR grows from the bed, SEA_SURFACE floats on open water and SHORE_LINE stands beside it. In shallow pools a SEA_FLOOR plant such as small dripleaf may rise above the water. An empty list grows nothing. Unset everywhere, pools have no plants.")
    private KList<IrisDecorator> decorators = null;
}
