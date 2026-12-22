package art.arcane.iris.structure.jigsaw;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.structure.graph.PlanarJigsawWorkcellResolver;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
@Description("Persistent authoring bounds and runtime availability for one planar jigsaw workcell.")
public class IrisJigsawWorkcell {
    @FreeText
    @Description("Optional author-facing name shown by Jigsaw Studio. The canonical archetype name is shown when this is blank.")
    private String displayName = "";

    @Description("The orientation-independent planar connector shape configured by this workcell.")
    private IrisJigsawWorkcellArchetype archetype = IrisJigsawWorkcellArchetype.BLANK;

    @MinNumber(PlanarJigsawWorkcellResolver.MIN_WIDTH)
    @MaxNumber(PlanarJigsawWorkcellResolver.MAX_WIDTH)
    @Description("The maximum canonical variant width that this workcell can contain, in blocks.")
    private int width = 16;

    @MinNumber(PlanarJigsawWorkcellResolver.MIN_HEIGHT)
    @MaxNumber(PlanarJigsawWorkcellResolver.MAX_HEIGHT)
    @Description("The maximum variant height that this workcell can contain, in blocks.")
    private int height = 16;

    @MinNumber(PlanarJigsawWorkcellResolver.MIN_DEPTH)
    @MaxNumber(PlanarJigsawWorkcellResolver.MAX_DEPTH)
    @Description("The maximum canonical variant depth that this workcell can contain, in blocks.")
    private int depth = 16;

    @Description("Whether pieces with this planar connector shape participate in assembly and vanilla export.")
    private boolean enabled = true;
}
