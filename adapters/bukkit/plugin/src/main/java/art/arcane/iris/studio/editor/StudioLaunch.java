package art.arcane.iris.studio.editor;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

/** Console shortcuts open only the review panel. The private file stays with the operator. */
public enum StudioLaunch {
    MANUAL, WEB, DESKTOP;

    /** The hosted editor, opened on its connection form. */
    public static final URI SITE = URI.create("https://iris-dimension-studio.web.app/#connect");

    public static StudioLaunch parse(String choice) {
        return valueOf(choice.toUpperCase(Locale.ROOT));
    }

    URI target(Path data) throws IOException {
        return switch (this) {
            case MANUAL -> throw new IllegalStateException("No application selected");
            case DESKTOP -> URI.create("iris-studio://connect");
            case WEB -> {
                Path directory = data.resolve("studio");
                if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) yield SITE;
                Path page = directory.resolve("index.html");
                if (Files.isSymbolicLink(directory) || !Files.isRegularFile(page, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Missing local Studio browser build");
                }
                yield URI.create(page.toUri().toASCIIString() + "#connect");
            }
        };
    }

    public void open(Path data) throws IOException {
        URI uri = target(data);
        Desktop.getDesktop().browse(uri);
    }
}
