package art.arcane.iris.pack.datapack.export.compile;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.generation.terrain.IrisDimensionTypeOptions;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.datapack.export.VanillaResourceIdentifier;
import art.arcane.iris.pack.datapack.export.ir.DimensionDef;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public final class DimensionStage implements CompileStage {
    private static final String DEFAULT_ROCK = "minecraft:stone";
    private static final String DEFAULT_FLUID = "minecraft:water";
    private static final float FULLBRIGHT_AMBIENT_LIGHT = 1.0f;

    @Override
    public String name() {
        return "dimension";
    }

    @Override
    public void apply(PackCompileContext context) {
        IrisDimension dimension = context.dimension();
        int minY = dimension.getMinHeight();
        String resource = "dimensions/" + dimension.getLoadKey();
        DimensionDef aligned = DimensionDef.aligned(
                VanillaResourceIdentifier.sanitizePath(dimension.getLoadKey()),
                minY,
                dimension.getMaxHeight() - minY,
                dimension.getLogicalHeight(),
                dimension.getFluidHeight() + minY,
                block(context, dimension.getRockPalette(), DEFAULT_ROCK, resource),
                block(context, dimension.getFluidPalette(), DEFAULT_FLUID, resource),
                new JsonObject(),
                context.diagnostics());
        IrisDimensionType type = new IrisDimensionType(
                dimension.getBaseDimension(),
                typeOptions(dimension),
                aligned.logicalHeight(),
                aligned.height(),
                aligned.minY());
        JsonObject typeJson = JsonParser.parseString(type.toJson(context.capabilities().target().get())).getAsJsonObject();
        // Minecraft reads has_fixed_time instead, which the environment sets.
        typeJson.remove("fixed_time");
        context.setDimensionDef(new DimensionDef(
                aligned.name(),
                aligned.minY(),
                aligned.height(),
                aligned.logicalHeight(),
                aligned.fluidHeight(),
                aligned.defaultBlock(),
                aligned.defaultFluid(),
                typeJson));
    }

    private static IrisDimensionTypeOptions typeOptions(IrisDimension dimension) {
        IrisDimensionTypeOptions options = dimension.getDimensionOptions();
        return dimension.isFullbright() ? options.copy().ambientLight(FULLBRIGHT_AMBIENT_LIGHT) : options;
    }

    private static String block(PackCompileContext context, IrisMaterialPalette palette, String standard, String resource) {
        return palette == null || palette.getPalette() == null ? standard : context.blocks().first(palette.getPalette(), standard, resource);
    }
}
