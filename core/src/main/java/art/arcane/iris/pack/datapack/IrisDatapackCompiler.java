package art.arcane.iris.pack.datapack;

import art.arcane.iris.BuildConstants;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;
import art.arcane.volmlib.util.collection.KList;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicIntegerArray;

public final class IrisDatapackCompiler {
    private IrisDatapackCompiler() {
    }

    public static List<File> collectPackRoots(Path dataDirectory, Path serverRoot) throws IOException {
        return CompilerPackRoots.collect(dataDirectory, serverRoot, true);
    }

    public static List<File> collectCompilerInputRoots(Path dataDirectory, Path serverRoot) throws IOException {
        return CompilerPackRoots.collect(dataDirectory, serverRoot, false);
    }

    public static String computeInputFingerprint(
            List<File> packRoots,
            List<IrisGeneratorBinding> bindings,
            IDataFixer fixer,
            boolean adjustVanillaHeight
    ) throws IOException {
        Objects.requireNonNull(fixer, "fixer");
        return computeInputFingerprint(
                packRoots,
                bindings,
                adjustVanillaHeight,
                compilerIdentity(fixer));
    }

    static String computeInputFingerprint(
            List<File> packRoots,
            List<IrisGeneratorBinding> bindings,
            boolean adjustVanillaHeight,
            String compilerIdentity
    ) throws IOException {
        return CompilerInputFingerprint.compute(packRoots, bindings, adjustVanillaHeight, compilerIdentity);
    }

    public static Map<String, String> computeRegistryRequirements(
            List<File> packRoots,
            IDataFixer fixer
    ) throws IOException {
        Objects.requireNonNull(packRoots, "packRoots");
        Objects.requireNonNull(fixer, "fixer");
        return CompilerRegistryRequirements.forPacks(packRoots, fixer);
    }

    public static Map<String, String> computeRegistryRequirements(
            IrisDimension dimension,
            IDataFixer fixer
    ) throws IOException {
        IrisDimension requiredDimension = Objects.requireNonNull(dimension, "dimension");
        IDataFixer requiredFixer = Objects.requireNonNull(fixer, "fixer");
        Objects.requireNonNull(requiredDimension.getLoader(), "Iris dimension loader");
        return CompilerRegistryRequirements.forDimension(requiredDimension, requiredFixer);
    }

    public static String compilerIdentity(IDataFixer fixer) {
        IDataFixer requiredFixer = Objects.requireNonNull(fixer, "fixer");
        return String.join(
                "|",
                Integer.toString(CompilerInputFingerprint.INPUT_FINGERPRINT_SCHEMA),
                BuildConstants.COMMIT,
                BuildConstants.MINECRAFT_VERSION,
                requiredFixer.getClass().getName(),
                Integer.toString(DataVersion.minSupportedPackFormat()),
                Integer.toString(DataVersion.getLatest().getPackFormat()));
    }

    public static CompilationResult compile(
            List<File> packRoots,
            KList<File> datapackRoots,
            List<IrisGeneratorBinding> bindings,
            IDataFixer fixer,
            boolean adjustVanillaHeight
    ) throws IOException {
        Objects.requireNonNull(packRoots, "packRoots");
        Objects.requireNonNull(datapackRoots, "datapackRoots");
        Objects.requireNonNull(fixer, "fixer");
        List<IrisGeneratorBinding> normalizedBindings = LevelStemBindings.normalize(bindings);
        if (datapackRoots.isEmpty()) {
            throw new IOException("No Iris datapack output roots were provided");
        }
        return new DatapackCompilation(datapackRoots, normalizedBindings, fixer).run(packRoots, adjustVanillaHeight);
    }

    public static void installRetainedRegistrySources(List<File> packRoots, Collection<File> datapackRoots,
                                                      IDataFixer fixer) throws IOException {
        RetainedRegistrySources.install(packRoots, datapackRoots, fixer, new CompilerPackHistories());
    }

    public record CompilationResult(int packCount, int dimensionCount, int biomeCount) {
    }

    public static final class DimensionHeight {
        private final IDataFixer fixer;
        private final AtomicIntegerArray[] dimensions = new AtomicIntegerArray[3];

        public DimensionHeight(IDataFixer fixer) {
            this.fixer = Objects.requireNonNull(fixer, "fixer");
            for (int index = 0; index < dimensions.length; index++) {
                dimensions[index] = new AtomicIntegerArray(new int[]{
                        Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE
                });
            }
        }

        public void merge(IrisDimension dimension) {
            AtomicIntegerArray values = dimensions[dimension.getBaseDimension().ordinal()];
            values.updateAndGet(0, current -> Math.min(current, dimension.getMinHeight()));
            values.updateAndGet(1, current -> Math.max(current, dimension.getMaxHeight()));
            values.updateAndGet(2, current -> Math.max(current, dimension.getLogicalHeight()));
        }

        public String[] jsonStrings() {
            IDataFixer.Dimension[] types = IDataFixer.Dimension.values();
            String[] output = new String[types.length];
            for (int index = 0; index < types.length; index++) {
                output[index] = jsonString(types[index]);
            }
            return output;
        }

        private String jsonString(IDataFixer.Dimension dimension) {
            AtomicIntegerArray values = dimensions[dimension.ordinal()];
            int minY = values.get(0);
            int maxY = values.get(1);
            int logicalHeight = values.get(2);
            if (minY == Integer.MAX_VALUE || maxY == Integer.MIN_VALUE || logicalHeight == Integer.MIN_VALUE) {
                return null;
            }
            return fixer.createDimension(dimension, minY, maxY - minY, logicalHeight, null).toString(4);
        }
    }
}
