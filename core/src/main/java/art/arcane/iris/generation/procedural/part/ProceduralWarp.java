package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

@Description("Moves rows and columns of the finished shape with noise before the materials and decorations go on. Each axis samples the coordinates left by the previous one.")
public final class ProceduralWarp {
    @Description("Turn off to see the object without this warp and keep its settings.")
    private boolean enabled = true;

    @Description("Noise in object coordinates. A smaller zoom makes tighter ripples. A style can use an expression or a fracture of its own.")
    private IrisGeneratorStyle noise = new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.4);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SHIFT)
    @Description("Farthest a row moves east or west, in blocks.")
    private ProceduralValue x = ProceduralValue.constant(3);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SHIFT)
    @Description("Farthest a column moves up or down. Columns with the roots of a grounded tree stay at their height.")
    private ProceduralValue y = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_SHIFT)
    @Description("Farthest a row moves north or south, in blocks.")
    private ProceduralValue z = ProceduralValue.constant(3);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_REACH)
    @Description("Blocks above the origin where sideways movement reaches full strength. Below that it fades to zero at the base. Zero moves the base too.")
    private ProceduralValue fade = ProceduralValue.constant(5);

    public boolean enabled() { return enabled; }
    public IrisGeneratorStyle noise() { return noise; }
    public ProceduralValue x() { return x; }
    public ProceduralValue y() { return y; }
    public ProceduralValue z() { return z; }
    public ProceduralValue fade() { return fade; }
}
