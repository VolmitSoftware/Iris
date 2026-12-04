package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.terrain.DimensionDatapackInstaller;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One compile of the used packs into the server's datapack roots: biomes and dimension types per dimension, the
 * shared dimension heights, retained registry sources, and the LevelStem of every bound world.
 */
final class DatapackCompilation {
    private final KList<File> datapackRoots;
    private final List<IrisGeneratorBinding> bindings;
    private final IDataFixer fixer;
    private final IrisDatapackCompiler.DimensionHeight height;
    private final Map<String, KSet<String>> biomes = new LinkedHashMap<>();
    private final Map<String, List<LevelStemBindings.DimensionCandidate>> dimensions = new LinkedHashMap<>();
    private final CompilerPackHistories histories = new CompilerPackHistories();
    private int packCount;
    private int dimensionCount;

    DatapackCompilation(KList<File> datapackRoots, List<IrisGeneratorBinding> bindings, IDataFixer fixer) {
        this.datapackRoots = datapackRoots;
        this.bindings = bindings;
        this.fixer = fixer;
        this.height = new IrisDatapackCompiler.DimensionHeight(fixer);
    }

    IrisDatapackCompiler.CompilationResult run(List<File> packRoots, boolean adjustVanillaHeight) throws IOException {
        CompilerOutputRoots.reset(datapackRoots);
        DimensionDatapackInstaller.clearGeneratedBiomeTags(datapackRoots);
        PackUse packUse = new PackUse(packRoots, bindings);
        histories.forEachDimensionPack(packRoots, (packRoot, data, aliasContext) ->
                compilePack(packRoot, data, aliasContext, packUse));
        DimensionDatapackInstaller.writeShared(datapackRoots, height, adjustVanillaHeight);
        CompilerOutputRoots.createDimensionTypeFolders(datapackRoots);
        RetainedRegistrySources.install(packRoots, datapackRoots, fixer, histories);
        LevelStemBindings.install(bindings, dimensions, datapackRoots);
        CompilerOutputRoots.validate(datapackRoots, dimensionCount, bindings.size());
        return new IrisDatapackCompiler.CompilationResult(packCount, dimensionCount, countBiomes());
    }

    private void compilePack(File packRoot, IrisData data, BiomeAliasContext aliasContext, PackUse packUse)
            throws IOException {
        int installedDimensions = 0;
        for (IrisDimension dimension : dimensionsOfUsedPack(packRoot, CompilerLoadedPack.load(data), packUse)) {
            compileDimension(packRoot, dimension, aliasContext);
            installedDimensions++;
            dimensionCount++;
        }
        if (installedDimensions > 0) {
            packCount++;
        }
    }

    private void compileDimension(File packRoot, IrisDimension dimension, BiomeAliasContext aliasContext)
            throws IOException {
        IrisLogging.debug("  Compiling Dimension " + dimension.getLoadFile().getPath());
        height.merge(dimension);
        dimensions.computeIfAbsent(dimension.getLoadKey(), ignored -> new ArrayList<>())
                .add(new LevelStemBindings.DimensionCandidate(
                        dimension,
                        packRoot.toPath().toAbsolutePath().normalize(),
                        aliasContext.generatedSource(
                                GenerationRegistryContractFactory.DIMENSION_TYPE_REGISTRY,
                                "iris:" + dimension.getDimensionTypeKey(),
                                dimension.getDimensionType().toJson(fixer),
                                fixer
                        )
                ));
        KSet<String> seenBiomes = biomes.computeIfAbsent(dimension.getLoadKey(), ignored -> new KSet<>());
        dimension.installBiomes(
                fixer,
                dimension::getLoader,
                datapackRoots,
                seenBiomes,
                aliasContext
        );
        dimension.installDimensionType(fixer, datapackRoots, aliasContext);
    }

    /**
     * A pack that cannot load stops the compile when a world uses it, so the server never starts that world without
     * its dimension; a pack no world uses is left out with a warning.
     */
    private static List<IrisDimension> dimensionsOfUsedPack(File packRoot, CompilerLoadedPack pack, PackUse packUse)
            throws IOException {
        if (pack.loads()) {
            return pack.dimensions();
        }
        List<String> users = packUse.worldsUsing(packRoot, pack.dimensionKeys());
        if (!users.isEmpty()) {
            throw new IOException("Iris pack " + packRoot + " cannot load (" + pack.refusal() + ") and world(s) "
                    + String.join(", ", users) + " use it. Fix the pack, then start the server again.");
        }
        IrisLogging.warn("Iris pack %s cannot load (%s). No world uses it, so it is left out and the server starts.",
                packRoot, pack.refusal());
        return List.of();
    }

    private int countBiomes() {
        int count = 0;
        for (KSet<String> values : biomes.values()) {
            count += values.size();
        }
        return count;
    }
}
