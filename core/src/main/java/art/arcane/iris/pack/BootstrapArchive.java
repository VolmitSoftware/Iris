package art.arcane.iris.pack;

import java.nio.file.Path;
import java.util.Objects;

/** A release archive and its SHA-256; the path is null when the pack is kept without a usable archive. */
record BootstrapArchive(Path path, String sha256) {
    BootstrapArchive {
        Objects.requireNonNull(sha256, "sha256");
    }
}
