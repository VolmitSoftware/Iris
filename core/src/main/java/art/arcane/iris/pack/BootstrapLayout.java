package art.arcane.iris.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** What makes a folder a usable bootstrap pack or a compiled datapack. */
final class BootstrapLayout {
    private BootstrapLayout() {
    }

    static boolean isPackRoot(Path path, DefaultPackBootstrapProvisioner.PackSpec spec) {
        return path != null
                && Files.isRegularFile(path.resolve("dimensions").resolve(spec.requiredDimension() + ".json"));
    }

    static void validatePackRoot(Path path, DefaultPackBootstrapProvisioner.PackSpec spec) throws IOException {
        if (!isPackRoot(path, spec)) {
            throw new IOException("Iris " + spec.key() + " release pack is missing dimensions/"
                    + spec.requiredDimension() + ".json at " + path);
        }
    }

    static boolean isDatapackRoot(Path path) {
        return isDatapackRoot(path, false);
    }

    static boolean isDatapackRoot(Path path, boolean requiresGeneratedTypes) {
        return path != null
                && Files.isRegularFile(path.resolve("pack.mcmeta"))
                && (!requiresGeneratedTypes || Files.isDirectory(path.resolve("data/iris/dimension_type")));
    }
}
