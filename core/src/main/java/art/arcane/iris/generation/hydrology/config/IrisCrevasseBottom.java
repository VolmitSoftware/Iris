package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("The bottom of a crevasse. Name a fluid or a fill, not both. With neither it is plain floor. Icicles and other growth come from the cave biome's own decorators, which also run inside the crack.")
@Data
public class IrisCrevasseBottom {
    public static final int MIN_DEPTH = 1;
    public static final int MAX_DEPTH = 6;

    @LocalReference("dimensions/hydrology.fluids[].name")
    @Description("Name of the fluid profile that stands in the bottom of the crack. It lies level, so the shallow ends stay dry. It cannot name a seam profile.")
    private String fluid = null;

    @Description("Blocks that fill the bottom of the crack, such as powder snow. Blocks that fall, such as gravel, are not allowed.")
    private IrisMaterialPalette fill = null;

    @ArrayType(type = Integer.class, min = 2)
    @Description("Depth of the fluid or fill in blocks, written as [min, max] within 1..6. At least two blocks of open crack always stay above it.")
    private KList<Integer> depth = new KList<>(1, 2);

    @Description("Solid blocks for the floor of the crack. Unset uses the floor of the cave biome.")
    private IrisMaterialPalette floor = null;
}
