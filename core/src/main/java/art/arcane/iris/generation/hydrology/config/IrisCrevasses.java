package art.arcane.iris.generation.hydrology.config;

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
@Description("Long narrow cracks in the floor of a cave, set by the cave biome at the floor or by the biome a named cave sets, tapered to a point at both ends and hidden in places under a thin lid that a pack can make breakable. A crack only opens where solid rock lies under and beside it, so it never drops into another cave, drains a pool or reaches lava.")
@Data
public class IrisCrevasses {
    public static final int MIN_CHANCE = 0;
    public static final int MAX_CHANCE = 1;
    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 40;
    public static final int MIN_WIDTH = 2;
    public static final int MAX_WIDTH = 8;
    public static final int MIN_DEPTH = 3;
    public static final int MAX_DEPTH = 24;

    @MinNumber(MIN_CHANCE)
    @MaxNumber(MAX_CHANCE)
    @Description("Chance per chunk to try for a crevasse. Most tries on short or broken floors find no room.")
    private double chance = 0.12D;

    @ArrayType(type = Integer.class, min = 2)
    @Description("Length in blocks from tip to tip, written as [min, max] within 8..40. A crack that runs out of floor before the min is not cut.")
    private KList<Integer> length = new KList<>(18, 34);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Width in blocks at the middle of the crack, written as [min, max] within 2..8. It narrows toward both tips and toward the bottom.")
    private KList<Integer> width = new KList<>(2, 4);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Blocks from the cave floor down to the crevasse floor at the middle of the crack, written as [min, max] within 3..24. Both ends slope up to the cave floor, so there is a way out. The default of 7 to 11 costs a player 4 to 8 health; from 23 on a fall kills.")
    private KList<Integer> depth = new KList<>(7, 11);

    @MinNumber(MIN_CHANCE)
    @MaxNumber(MAX_CHANCE)
    @Description("Chance for a side crack to split off.")
    private double forkChance = 0.25D;

    @Description("Solid blocks that bridge the top of the crack, level with the cave floor, such as brittle ice. Unset leaves the crack open.")
    private IrisMaterialPalette lid = null;

    @MinNumber(MIN_CHANCE)
    @MaxNumber(MAX_CHANCE)
    @Description("Share of the crack the lid still covers. The rest has fallen in, and some of it lies on the bottom.")
    private double lidCover = 0.75D;

    @Description("Solid blocks for the sides of the crack, such as blue ice. Unset uses the wall of the cave biome.")
    private IrisMaterialPalette walls = null;

    @Description("What lies at the bottom.")
    private IrisCrevasseBottom bottom = new IrisCrevasseBottom();
}
