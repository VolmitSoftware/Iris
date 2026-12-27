package art.arcane.iris.generation.hydrology.config;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Lava deep under the ground. Each place floods one hollow of the caves as far as its rock holds, so a lake has the shape of the cave around it. Streams run down the cave floor into the lake, filling the dips and dropping from the ledges on their way, and falls come out of cracks in the walls. Caves whose hydrology policy names another fluid stay free of it, and places with a structure or water stay dry.")
@Data
public class IrisLavaCaves {
    @Description("Fills hollows of deep caves with lava.")
    private boolean enabled = false;

    @MinNumber(HydrologySettings.MIN_LAVA_SPACING)
    @MaxNumber(HydrologySettings.MAX_LAVA_SPACING)
    @Description("Size in blocks of the square cells of the site grid, in steps of 16. Each cell holds at most one place with lava.")
    private int spacing = 288;

    @Required
    @LocalReference("hydrology.fluids[].name")
    @Description("Name of the fluid profile of the lakes, streams and falls.")
    private String fluid = "lava";

    @ArrayType(type = Integer.class, min = 2)
    @Description("World Y of the lake surfaces, written as [min, max]. Streams and falls start up to 30 blocks higher. Keep it well below the caves that hold water.")
    private KList<Integer> height = new KList<>(-244, -204);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Surface of a lake in square blocks, written as [min, max].")
    private KList<Integer> area = new KList<>(140, 1500);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Chance that a place floods the largest cave it finds, up to floodArea.")
    private double floodChance = 0.2D;

    @MinNumber(HydrologySettings.MIN_LAVA_AREA)
    @MaxNumber(HydrologySettings.MAX_LAVA_AREA)
    @Description("Largest surface of a flooded cave in square blocks.")
    private int floodArea = 5000;

    @ArrayType(type = Integer.class, min = 2)
    @Description("Streams that run into a lake, written as [min, max]. A cave without a slope that leads down to the lake gets fewer.")
    private KList<Integer> streams = new KList<>(1, 3);

    @ArrayType(type = Integer.class, min = 2)
    @Description("Falls from the walls onto a lake, written as [min, max]. A cave without steep walls beside the lake gets fewer.")
    private KList<Integer> falls = new KList<>(1, 3);

    @Description("Solid blocks in patches on the floor and walls around the lava, on its banks and islands. They thin out into the rock of the cave.")
    private IrisMaterialPalette shore = new IrisMaterialPalette().qclear().qadd("minecraft:tuff").qadd("minecraft:basalt").qadd("minecraft:blackstone")
            .qadd("minecraft:smooth_basalt").qadd("minecraft:basalt").qadd("minecraft:tuff").setStyle(NoiseStyle.SIMPLEX.style()).setZoom(0.09D);

    @Description("Solid blocks of the crust that drifts on a lake, and of the rock right beside the lava.")
    private IrisMaterialPalette crust = new IrisMaterialPalette().qclear().qadd("minecraft:smooth_basalt").qadd("minecraft:basalt").qadd("minecraft:magma_block")
            .qadd("minecraft:blackstone").qadd("minecraft:magma_block").setStyle(NoiseStyle.SIMPLEX.style()).setZoom(0.07D);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("Share of a lake under crust. It is thickest along the shore.")
    private double crustCover = 0.16D;
}
