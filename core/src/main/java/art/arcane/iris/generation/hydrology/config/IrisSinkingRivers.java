package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Side rivers that turn into the ground shortly before they would join a larger river. The water runs into a cave mouth and drops through runs, waterfalls and pools down to a hall with a lake.")
@Data
public class IrisSinkingRivers {
    @Description("Sends side rivers underground.")
    private boolean enabled = true;

    @MinNumber(HydrologySettings.MIN_SINK_CHANCE)
    @MaxNumber(HydrologySettings.MAX_SINK_CHANCE)
    @Description("Chance that a side river with enough rock around its last stretch goes underground.")
    private double chance = 0.9D;

    @ArrayType(type = Integer.class, min = 2)
    @Description("Length of the cave in blocks along its winding centre line, written as [min, max], each from 64 to 512. A river without room for the min stays on the surface.")
    private KList<Integer> length = new KList<>(160, 420);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Blocks from the river at the cave mouth down to the lake in the hall, written as [min, max], each from 8 to 320.")
    private KList<Integer> drop = new KList<>(60, 140);

    @MinNumber(HydrologySettings.MIN_SINK_LOWEST_Y)
    @MaxNumber(HydrologySettings.MAX_SINK_LOWEST_Y)
    @Description("Lowest world Y that any part of the cave may reach. Keep it above the lava level of the caves.")
    private int lowestY = -100;

    @ArrayType(type = Double.class, min = 2)
    @Description("Half-width of the passage in blocks, written as [min, max], each from 2 to 16. The pools below waterfalls open wider than this.")
    private KList<Double> radius = new KList<>(4D, 7D);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Height of the roof above the water in blocks, written as [min, max], each from 3 to 32.")
    private KList<Integer> headroom = new KList<>(5, 11);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Height of the waterfalls in blocks, written as [min, max], each from 2 to 32.")
    private KList<Integer> fallHeight = new KList<>(3, 20);

    @ArrayType(type = Double.class, min = 2)
    @Description("Half-width in blocks of the hall at the end, written as [min, max], each from 6 to 32.")
    private KList<Double> hallRadius = new KList<>(12D, 20D);

    @MinNumber(HydrologySettings.MIN_LINK_CHANCE)
    @MaxNumber(HydrologySettings.MAX_LINK_CHANCE)
    @Description("Chance that a dry tunnel leads from the hall into the cave passages named by underground.passages.")
    private double linkChance = 0.9D;

    @MinNumber(HydrologySettings.MIN_SINK_ROUGHNESS)
    @MaxNumber(HydrologySettings.MAX_SINK_ROUGHNESS)
    @Description("How irregular the walls, roof and floor are. 0 leaves smooth arched tubes; 1 gives deep overhangs, hanging rock and pockets.")
    private double roughness = 0.6D;

    @RegistryListResource(IrisBiome.class)
    @Description("Cave biome that paints the walls and floors of the cave. Empty keeps the cave biomes around it.")
    private String biome = "";
}
