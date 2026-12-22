package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("A named fluid. Tiers, ponds, cave pools and hydrology policies pick a fluid by its name.")
@Data
public class IrisFluidProfile {
    @Required
    @FreeText
    @Description("Name that tiers, ponds, cave pools and hydrology policies use to pick this fluid.")
    private String name = "water";

    @Required
    @Description("Blocks that fill the water feature.")
    private IrisMaterialPalette palette = new IrisMaterialPalette().qclear().qadd("minecraft:water");

    @LocalReference("hydrology.fluids[].name")
    @Description("Name of another fluid profile that lines this fluid's edge where it touches a different fluid or the sea, such as obsidian where lava meets water. The seam profile may hold solid blocks and serves only as a seam. Unset leaves the two fluids side by side.")
    private String seam = null;
}
