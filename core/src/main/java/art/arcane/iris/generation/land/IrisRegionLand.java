package art.arcane.iris.generation.land;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Land from a Minecraft, datapack or mod dimension")
@Data
public class IrisRegionLand {
    @Required
    @FreeText
    @Description("The dimension the land comes from, such as minecraft:overworld.")
    private String dimension = "";

    @MinNumber(PackLimits.MIN_LAND_BEND)
    @MaxNumber(PackLimits.MAX_LAND_BEND)
    @Description("How much of the height difference at the border this land takes. 0 bends only the Iris side, 1 bends only this land.")
    private double bend = 0.5;

    @MinNumber(PackLimits.MIN_LAND_BORDER)
    @MaxNumber(PackLimits.MAX_LAND_BORDER)
    @Description("How many blocks from the border each side bends.")
    private int border = 96;
}
