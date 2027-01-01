package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

@Description("Changes the shape before materials, wear and decoration. Each operation receives the blocks left by the previous one.")
public final class ProceduralWarp {
    @Description("Turn off to see the object without this warp and keep its settings.")
    private boolean enabled = true;

    @Description("Noise in object coordinates. A smaller zoom makes tighter ripples. A style can use an expression or a fracture of its own.")
    private IrisGeneratorStyle noise = new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.4);

    @MinNumber(-PackLimits.MAX_PROCEDURAL_SHIFT)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SHIFT)
    @Description("Farthest a row moves east or west, in blocks.")
    private ProceduralValue x = ProceduralValue.constant(3);

    @MinNumber(-PackLimits.MAX_PROCEDURAL_SHIFT)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SHIFT)
    @Description("Farthest a column moves up or down. Columns with the roots of a grounded tree stay at their height.")
    private ProceduralValue y = ProceduralValue.constant(0);

    @MinNumber(-PackLimits.MAX_PROCEDURAL_SHIFT)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SHIFT)
    @Description("Farthest a row moves north or south, in blocks.")
    private ProceduralValue z = ProceduralValue.constant(3);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Blocks above the origin where sideways movement reaches full strength. Below that it fades to zero at the base. Zero moves the base too.")
    private ProceduralValue fade = ProceduralValue.constant(5);

    @Description("What to do with the selected blocks.")
    private WarpMode mode = WarpMode.NOISE;

    @MinNumber(-180)
    @MaxNumber(180)
    @Description("Degrees of twist, percent of taper or inflation, or a distance in blocks. Cut and copy counts use up to 32 steps.")
    private ProceduralValue amount = ProceduralValue.constant(4);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Height of a bend or twist, radius of influence, fragment size, or spacing between copies.")
    private ProceduralValue span = ProceduralValue.constant(16);

    @MinNumber(-PackLimits.MAX_PROCEDURAL_REACH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("East position of the pivot in blocks.")
    private int pivotX = 0;

    @MinNumber(-PackLimits.MAX_PROCEDURAL_REACH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Height of the pivot in blocks.")
    private int pivotY = 0;

    @MinNumber(-PackLimits.MAX_PROCEDURAL_REACH)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("South position of the pivot in blocks.")
    private int pivotZ = 0;

    @Description("Which blocks to change. Without a mask the whole object is selected.")
    private WarpMask mask;

    @Description("Limit this operation to particular variants, themes or ages.")
    private ProceduralCondition when;

    @Description("Changes the noise and range rolls for this stage without changing the seed of the object.")
    private int salt = 0;

    public WarpMode mode() { return mode; }
    public ProceduralValue amount() { return amount; }
    public ProceduralValue span() { return span; }
    public int pivotX() { return pivotX; }
    public int pivotY() { return pivotY; }
    public int pivotZ() { return pivotZ; }
    public WarpMask mask() { return mask; }
    public ProceduralCondition when() { return when; }
    public int salt() { return salt; }

    public boolean enabled() { return enabled; }
    public IrisGeneratorStyle noise() { return noise; }
    public ProceduralValue x() { return x; }
    public ProceduralValue y() { return y; }
    public ProceduralValue z() { return z; }
    public ProceduralValue fade() { return fade; }
}
