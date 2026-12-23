package art.arcane.iris.generation.hydrology.config;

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
@Description("A wide dry bed with narrower water winding through it. The tier's halfWidth is then the half-width of the whole bed, and the rest of the bed is dry ground just above the water, painted with the bed blocks. Needs edge CONTOUR.")
@Data
public class IrisHydrologyRiverbed {
    @Description("Gives this tier's channels a bed wider than their water.")
    private boolean enabled = false;

    @MinNumber(0.1)
    @MaxNumber(1)
    @Description("Share of the bed's width the water fills.")
    private double water = 0.3D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far the water moves to the outside of a bend, which leaves the inside dry. 0 keeps it in the middle.")
    private double lean = 0.65D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How far the water wanders across the bed on its own, on straight stretches too.")
    private double wander = 0.3D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How much the width of the water changes along the river. 0 keeps one width.")
    private double variation = 0.45D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How many side arms leave the water and join it again further down, with an island between. 0 makes none. Steep and narrow stretches never have any.")
    private double arms = 0.6D;

    @ArrayType(type = Double.class, min = 2)
    @Description("Width of the side arms as a share of the main water, written as [min, max].")
    private KList<Double> armSize = new KList<>(0.2D, 0.5D);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Share of the high, dry parts of the bed that carry the bank blocks and their plants. The rest stays bare.")
    private double overgrown = 0.4D;
}
