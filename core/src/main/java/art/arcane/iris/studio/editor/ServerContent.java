package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.catalog.WorldgenCatalog;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** What a server runs beside Iris. Both answers are asked for on the server thread. */
public interface ServerContent {
    enum Kind {
        MOD,
        DATAPACK
    }

    /** @param roots the file of a mod or datapack, or its folders */
    record Source(Kind kind, String id, String name, String version, List<Path> roots) {
        public Source {
            roots = List.copyOf(roots);
        }
    }

    List<Source> sources();

    /** Empty on a server that does not read its registries. */
    default CompletableFuture<Optional<WorldgenCatalog>> worldgen() {
        return CompletableFuture.completedFuture(Optional.empty());
    }

    /** The enabled datapacks in the folder of the world, without the one that Iris writes. */
    static List<Source> datapacks(Path folder, Collection<String> enabled) {
        List<Source> packs = new ArrayList<>();
        for (String id : enabled) {
            if (!id.startsWith("file/") || id.equals("file/iris")) {
                continue;
            }
            String file = id.substring("file/".length());
            Path path = folder.resolve(file).normalize();
            if (!folder.normalize().equals(path.getParent())) {
                continue;
            }
            String name = file.replaceFirst("(?i)\\.zip$", "");
            packs.add(new Source(Kind.DATAPACK, name, name, "", List.of(path)));
        }
        return packs;
    }
}
