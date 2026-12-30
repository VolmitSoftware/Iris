package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import java.util.List;

@Description("Only blocks that pass every selection move. Tests use the object as it enters this stage.")
public final class WarpMask {
    @LocalReference(value = "materials[].role", open = true)
    @ArrayType(type = String.class)
    @Description("Which roles the operation affects. Leave empty for all roles.")
    private List<String> on = List.of();

    @Description("Limit the selection by the shape of the object.")
    private WarpRegion region = WarpRegion.ALL;

    @Description("Lowest layer relative to the origin, included.")
    private int bottom = -PackLimits.MAX_PROCEDURAL_REACH;

    @Description("Highest layer relative to the origin, included.")
    private int top = PackLimits.MAX_PROCEDURAL_REACH;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Select columns where this stage's noise meets or exceeds this value. Zero ignores noise.")
    private double threshold = 0;

    @ArrayType(type = String.class)
    @FreeText
    @Description("Painted rows. Use 1 to include a cell and 0 to exclude it. The grid fits the incoming silhouette, left to right and top to bottom. Empty selects the whole silhouette.")
    private List<String> stencil = List.of();

    @Description("Project the painted rows down from above, north to south, instead of through the front from top to bottom.")
    private boolean overhead = false;

    @Description("Keep foundations, floors, stairs, doors, furniture, anchors and cleared rooms in place. Prevent this stage from filling their passageways, even when inverted.")
    private boolean protectAccess = false;

    public boolean protectAccess() { return protectAccess; }

    @Description("Select everything outside the combined mask instead.")
    private boolean invert = false;

    public List<String> on() { return on == null ? List.of() : on; }
    public WarpRegion region() { return region; }
    public int bottom() { return bottom; }
    public int top() { return top; }
    public double threshold() { return threshold; }
    public List<String> stencil() { return stencil == null ? List.of() : stencil; }
    public boolean overhead() { return overhead; }

    public boolean validStencil() {
        if (stencil().isEmpty()) return true;
        String first = stencil.getFirst();
        if (first == null || first.isEmpty() || first.length() > PackLimits.MAX_PROCEDURAL_REACH || stencil.size() > PackLimits.MAX_PROCEDURAL_REACH) return false;
        for (String row : stencil) {
            if (row == null || row.length() != first.length() || !row.matches("[01]+")) return false;
        }
        return true;
    }

    public boolean invert() { return invert; }
}
