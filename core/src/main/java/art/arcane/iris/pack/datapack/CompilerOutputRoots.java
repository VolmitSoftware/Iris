package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.AtomicDirectoryPublisher;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;

/** The datapack folders a compile writes: emptied before, and checked for completeness after. */
final class CompilerOutputRoots {
    private static final String DIMENSION_TYPE_FOLDER = "data/iris/dimension_type";

    private CompilerOutputRoots() {
    }

    static void reset(Collection<File> datapackRoots) throws IOException {
        for (File datapackRoot : datapackRoots) {
            Path root = datapackRoot.toPath().toAbsolutePath().normalize();
            if (Files.isSymbolicLink(root)) {
                throw new IOException("Iris datapack output root is a symbolic link: " + root);
            }
            if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Iris datapack output root is not a directory: " + root);
                }
                AtomicDirectoryPublisher.deleteTree(root);
            }
            Files.createDirectories(root);
        }
    }

    /** The dimension type folder exists in every compiled datapack, so one built only from left-out packs reads as complete. */
    static void createDimensionTypeFolders(Collection<File> datapackRoots) throws IOException {
        for (File datapackRoot : datapackRoots) {
            Files.createDirectories(datapackRoot.toPath().resolve(DIMENSION_TYPE_FOLDER));
        }
    }

    static void validate(
            Collection<File> datapackRoots,
            int dimensionCount,
            int levelStemCount
    ) throws IOException {
        for (File datapackRoot : datapackRoots) {
            Path root = datapackRoot.toPath();
            if (!Files.isRegularFile(root.resolve("pack.mcmeta"))) {
                throw new IOException("Iris datapack metadata was not generated at " + root);
            }
            if (dimensionCount > 0 && !Files.isDirectory(root.resolve(DIMENSION_TYPE_FOLDER))) {
                throw new IOException("Iris dimension types were not generated at " + root);
            }
            if (levelStemCount > 0 && !Files.isDirectory(root.resolve("data/iris/dimension"))) {
                throw new IOException("Iris LevelStem bindings were not generated at " + root);
            }
        }
    }
}
