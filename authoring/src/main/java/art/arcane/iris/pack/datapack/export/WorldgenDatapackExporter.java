package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.PackCompiler;
import art.arcane.iris.pack.datapack.export.compile.noise.NoiseStyleCompiler;
import art.arcane.iris.pack.datapack.export.compile.noise.StyleCompiler;
import art.arcane.iris.pack.datapack.export.emit.UnusedResourcePruner;
import art.arcane.iris.pack.datapack.export.emit.WorldgenJsonWriter;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import art.arcane.iris.pack.datapack.export.lower.GenerationBudget;
import art.arcane.iris.pack.datapack.export.lower.GenerationCostCounter;
import art.arcane.iris.pack.datapack.export.lower.VanillaBounds;
import art.arcane.iris.pack.loading.IrisData;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class WorldgenDatapackExporter {
    private static final Pattern UNSAFE_FILE_CHARACTER = Pattern.compile("[^A-Za-z0-9._-]");

    private final Function<DataVersion, WorldgenJsonWriter> writers;
    private final PackCompiler compiler;

    public WorldgenDatapackExporter(Function<DataVersion, WorldgenJsonWriter> writers, PackCompiler compiler) {
        this.writers = Objects.requireNonNull(writers);
        this.compiler = Objects.requireNonNull(compiler);
    }

    public static WorldgenDatapackExporter create() {
        return new WorldgenDatapackExporter(WorldgenJsonWriter::forTarget, PackCompiler.create());
    }

    public WorldgenExportResult export(WorldgenExportRequest request, Consumer<String> stages) throws IOException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(stages);
        ExportPlan plan;
        try {
            plan = plan(request);
        } catch (IllegalArgumentException exception) {
            return WorldgenExportResult.failed(exception.getMessage());
        }
        File pack = request.pack().toFile();
        stages.accept("load");
        IrisData data = IrisData.openRuntime(pack);
        try {
            IrisDimension dimension = data.getDimensionLoader().load(request.dimension(), false);
            if (dimension == null) {
                return WorldgenExportResult.failed("Dimension '" + request.dimension() + "' was not found in pack '" + pack.getName() + "'.");
            }
            List<ExportDiagnostic> diagnostics = new ArrayList<>();
            PackCompileContext context = compileContext(data, dimension, plan, request.objects(), diagnostics, NoiseStyleCompiler.create(diagnostics));
            ExportIr ir = compiler.compile(context, stages);
            return publish(plan, ir, context.biomeCodes().loadKeyByBiomeId(), stages);
        } finally {
            data.close();
        }
    }

    /**
     * What an export would leave out, as far as that shows without calculating noise, buildings or objects. Writes nothing.
     */
    public static List<ExportDiagnostic> limits(WorldgenExportRequest request) {
        ExportPlan plan = plan(request);
        IrisData data = IrisData.openRuntime(request.pack().toFile());
        try {
            IrisDimension dimension = data.getDimensionLoader().load(request.dimension(), false);
            if (dimension == null) {
                throw new IllegalArgumentException("Dimension '" + request.dimension() + "' was not found.");
            }
            List<ExportDiagnostic> diagnostics = new ArrayList<>();
            return PackCompiler.limits().diagnose(compileContext(data, dimension, plan, request.objects(), diagnostics, NoiseStyleCompiler.limits(diagnostics)));
        } finally {
            data.close();
        }
    }

    private static ExportPlan plan(WorldgenExportRequest request) {
        DataVersion target = WorldgenExportTargets.resolve(request.version());
        WorldgenExportMode mode = WorldgenExportMode.parse(request.mode());
        String namespace = VanillaResourceIdentifier.requireNamespace(request.namespace(), "export namespace");
        String fileName = UNSAFE_FILE_CHARACTER.matcher(request.dimension()).replaceAll("-") + "-" + target.getVersion() + ".zip";
        return new ExportPlan(target, mode, namespace, request.exportRoot().resolve(fileName));
    }

    private WorldgenExportResult publish(ExportPlan plan, ExportIr ir, Map<String, String> loadKeyByBiomeId, Consumer<String> stages) throws IOException {
        stages.accept("write");
        GenerationCost routerCost = GenerationCostCounter.count(ir.router(), VanillaBounds.of(ir.namespace(), ir.noises()), ir.target());
        SortedMap<String, byte[]> files = writers.apply(plan.target()).write(ir);
        stages.accept("prune");
        UnusedResourcePruner.Pruned pruned = UnusedResourcePruner.prune(files);
        GenerationCost cost = routerCost.withDensityFunctionBytes(GenerationCost.densityFunctionBytes(pruned.files()));
        stages.accept("publish");
        writeZip(pruned.files(), plan.destination());
        List<ExportDiagnostic> costDiagnostics = GenerationBudget.check(cost, ir.dimension().name());
        List<ExportDiagnostic> diagnostics = new ArrayList<>(ir.diagnostics().size() + pruned.diagnostics().size() + costDiagnostics.size());
        diagnostics.addAll(ir.diagnostics());
        diagnostics.addAll(costDiagnostics);
        diagnostics.addAll(pruned.diagnostics());
        return WorldgenExportResult.exported(plan.destination(), diagnostics, loadKeyByBiomeId);
    }

    private static void writeZip(SortedMap<String, byte[]> files, Path destination) throws IOException {
        Files.createDirectories(destination.getParent());
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(destination))) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                ZipEntry entry = new ZipEntry(file.getKey());
                entry.setTime(0L);
                output.putNextEntry(entry);
                output.write(file.getValue());
                output.closeEntry();
            }
        }
    }

    private static PackCompileContext compileContext(IrisData data, IrisDimension dimension, ExportPlan plan, boolean objects,
                                                     List<ExportDiagnostic> diagnostics, StyleCompiler styles) {
        return PackCompileContext.builder()
                .data(data)
                .dimension(dimension)
                .capabilities(ExportCapabilities.forTarget(plan.target()))
                .namespace(plan.namespace())
                .mode(plan.mode())
                .objects(objects)
                .diagnostics(diagnostics)
                .styles(styles)
                .build();
    }

    private record ExportPlan(DataVersion target, WorldgenExportMode mode, String namespace, Path destination) {
    }
}
