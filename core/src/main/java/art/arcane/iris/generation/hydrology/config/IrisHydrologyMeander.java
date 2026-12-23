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
@Description("How a channel bends along its course. Only shape applies to SINE; the other settings shape KINOSHITA and WINDING bends.")
@Data
public class IrisHydrologyMeander {
    @Description("The curve the bends follow.")
    private IrisMeanderShape shape = IrisMeanderShape.SINE;

    @MinNumber(10)
    @MaxNumber(85)
    @Description("Largest angle in degrees between the channel and its valley. Higher makes tighter loops.")
    private double angle = 72D;

    @MinNumber(2)
    @MaxNumber(40)
    @Description("Length of one full pair of bends, in channel widths.")
    private double wavelength = 11D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Random spread of each bend's length and size, so no two bends match.")
    private double irregularity = 0.45D;

    @MinNumber(-0.2)
    @MaxNumber(0.2)
    @Description("How far each bend leans downstream.")
    private double skew = 0.03D;

    @MinNumber(-0.2)
    @MaxNumber(0.2)
    @Description("How much each bend fattens at its apex.")
    private double fatness = 0.06D;

    @MinNumber(0.001)
    @MaxNumber(0.5)
    @Description("Valley gradient, in blocks of drop per block, at which the bends shrink to about 30% of their size. Steeper channels run straighter.")
    private double steepSlope = 0.08D;

    @MinNumber(0)
    @MaxNumber(0.5)
    @Description("Only for WINDING. Share of the bend length over which the valley line is smoothed before it bends. 0 keeps every turn of the drainage path, higher gives calmer and longer curves.")
    private double smoothing = 0.22D;

    @ArrayType(type = Double.class, min = 2)
    @Description("Only for WINDING. Shortest and longest pair of bends in blocks, written as [min, max], whatever the channel width asks for.")
    private KList<Double> bendLength = new KList<>(38D, 230D);
}
