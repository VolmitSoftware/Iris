package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationRegistryContract;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The world generation histories one compile reads, each inspected once: which registry contracts they retain,
 * and how the biomes of a pack they retain must be named.
 */
final class CompilerPackHistories {
    private final Map<Path, GenerationHistory.PackInspection> histories = new LinkedHashMap<>();

    /** Opens each pack that has dimensions, bound to the registry contract that retains it, in order. */
    void forEachDimensionPack(List<File> packRoots, PackVisitor visitor) throws IOException {
        for (File packRoot : packRoots) {
            PackDirectoryResolver.requireSafePackTree(packRoot);
            if (!CompilerPackRoots.hasDimensions(packRoot.toPath())) {
                continue;
            }
            BiomeAliasContext aliasContext = aliasContext(packRoot.toPath());
            IrisData data = IrisData.openDatapackCompiler(packRoot);
            try {
                if (aliasContext.retainedContract() != null) {
                    data.bindGenerationRegistryContract(aliasContext.retainedContract());
                }
                visitor.visit(packRoot, data, aliasContext);
            } finally {
                data.close();
            }
        }
    }

    /** Every registry contract the histories of these packs retain, once per fingerprint in fingerprint order. */
    List<GenerationRegistryContract> retainedContracts(List<File> packRoots) throws IOException {
        Map<String, GenerationRegistryContract> contracts = new TreeMap<>();
        Set<Path> loadedWorlds = new LinkedHashSet<>();
        for (File pack : packRoots) {
            Path dimensionRoot = historyDimensionRoot(pack.toPath());
            if (dimensionRoot == null || !loadedWorlds.add(dimensionRoot)) {
                continue;
            }
            for (GenerationEpoch epoch : inspect(dimensionRoot).manifest().epochs()) {
                contracts.putIfAbsent(epoch.registryContract().fingerprint(), epoch.registryContract());
            }
        }
        return List.copyOf(contracts.values());
    }

    BiomeAliasContext aliasContext(Path packRoot) throws IOException {
        Path normalizedRoot = packRoot.toAbsolutePath().normalize();
        Path rootParent = normalizedRoot.getParent();
        if (rootParent == null || !"pack".equals(normalizedRoot.getFileName().toString())) {
            return BiomeAliasContext.contentAddressedOnly();
        }
        if ("iris".equals(rootParent.getFileName().toString())) {
            return BiomeAliasContext.legacyPack();
        }

        Path dimensionRoot = historyDimensionRoot(normalizedRoot);
        if (dimensionRoot == null) {
            return BiomeAliasContext.contentAddressedOnly();
        }

        String epochId = rootParent.getFileName().toString();
        GenerationHistory.PackInspection history = inspect(dimensionRoot);
        GenerationEpoch epoch = history.manifest().epoch(epochId).orElseThrow(
                () -> new IOException("Retained Iris pack is not referenced by its generation history: "
                        + normalizedRoot)
        );
        Path expectedRoot = history.paths().packRoot(epochId).toAbsolutePath().normalize();
        if (!expectedRoot.equals(normalizedRoot)) {
            throw new IOException("Retained Iris pack does not match its generation history: " + normalizedRoot);
        }
        return BiomeAliasContext.retained(epoch.registryContract());
    }

    private GenerationHistory.PackInspection inspect(Path dimensionRoot) throws IOException {
        Path root = dimensionRoot.toAbsolutePath().normalize();
        GenerationHistory.PackInspection history = histories.get(root);
        if (history == null) {
            history = GenerationHistory.inspectPacks(root);
            histories.put(root, history);
        }
        return history;
    }

    /** The world folder whose history retains this pack, or null when the pack is not an epoch pack. */
    private static Path historyDimensionRoot(Path packRoot) {
        Path pack = packRoot.toAbsolutePath().normalize();
        Path epoch = pack.getParent();
        Path epochs = epoch == null ? null : epoch.getParent();
        Path generation = epochs == null ? null : epochs.getParent();
        Path iris = generation == null ? null : generation.getParent();
        if (iris == null || iris.getParent() == null || !"pack".equals(pack.getFileName().toString())
                || !"epochs".equals(epochs.getFileName().toString())
                || !"generation".equals(generation.getFileName().toString())
                || !"iris".equals(iris.getFileName().toString())) {
            return null;
        }
        return iris.getParent();
    }

    @FunctionalInterface
    interface PackVisitor {
        void visit(File packRoot, IrisData data, BiomeAliasContext aliasContext) throws IOException;
    }
}
