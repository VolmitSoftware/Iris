package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.ExportedBiomes;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;

public final class StructureStage implements CompileStage {
    @Override
    public String name() {
        return "structures";
    }

    @Override
    public void apply(PackCompileContext context) {
        StructureDefinitions definitions = new StructureDefinitions(context.vanilla());
        ExportedBiomes biomes = ExportedBiomes.load(context);
        new NativeStructureOverrides(context, definitions).apply(PlacementCompiler.suppressedSources(context));
        LayoutStructures layouts = new LayoutStructures(context);
        new PlacementCompiler(context, definitions, biomes, layouts::structure).compile();
        layouts.emitLoot();
    }
}
