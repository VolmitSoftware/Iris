package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Breaks waterfalls over rough rock. The water drops from slab to slab at different depths and heights instead of in one flat sheet, dry rocks split it, and broken rock stands beside the fall and at its foot. Applies to every drop of at least waterfallMinDrop blocks. Painted with the rock blocks of the tier's materials. Needs edge CONTOUR.")
@Data
public class IrisHydrologyFalls {
    @Description("Breaks this tier's waterfalls over rough rock.")
    private boolean enabled = false;

    @MinNumber(0)
    @MaxNumber(2)
    @Description("Blocks a waterfall stretches along the river for every block it drops. 0 keeps the water falling straight down, 1 makes a long cascade.")
    private double run = 0.6D;

    @MinNumber(1.5)
    @MaxNumber(6)
    @Description("Width in blocks of the rock slabs the water breaks over.")
    private double size = 2.4D;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Share of the slabs at the sides of the water that stand dry above it. The middle of the water always stays open.")
    private double rocks = 0.4D;
}
