package art.arcane.iris.structure.layout;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
@Description("One required chamber. Connect it to an earlier room to make a branch.")
public class IrisDungeonStage {
    @Required
    @FreeText
    @Description("Unique name of this room within the route.")
    private String id = "";

    @FreeText
    @Description("The earlier room to grow from. Empty follows the previous room. The first room starts at the entrance.")
    private String from = "";

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_DUNGEON_LEVELS - 1)
    @Description("Level below the entrance, starting at zero. Set Levels high enough to include it.")
    private int level = 0;

    @Description("Design and furniture for this chamber. Weight, zone and copy limits apply only to randomly drawn rooms.")
    private IrisDungeonRoom chamber = new IrisDungeonRoom();
}
