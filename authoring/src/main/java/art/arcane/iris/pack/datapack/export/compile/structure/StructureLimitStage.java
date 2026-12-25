package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.pack.datapack.export.compile.CompileStage;
import art.arcane.iris.pack.datapack.export.compile.ExportedBiomes;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import com.google.gson.JsonObject;

import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Reports what the placements of structures lose without building a site of a layout.
 */
public final class StructureLimitStage implements CompileStage {
    @Override
    public String name() {
        return "structures";
    }

    @Override
    public void apply(PackCompileContext context) {
        StructureDefinitions definitions = new StructureDefinitions(context.vanilla());
        new NativeStructureOverrides(context, definitions).apply(PlacementCompiler.suppressedSources(context));
        SortedSet<String> placed = new TreeSet<>();
        new PlacementCompiler(context, definitions, ExportedBiomes.load(context), (structure, underground, lowest, highest, onFloor, biomes) -> {
            placed.add(structure.getLoadKey());
            return Optional.of(new JsonObject());
        }).compile();
        for (String structure : placed) {
            context.diagnostics().add(new ExportDiagnostic(ExportLimit.LAYOUT_STRUCTURE,
                    "structures/" + structure, "Its layout exports as fixed sites that repeat across the world"));
        }
    }
}
