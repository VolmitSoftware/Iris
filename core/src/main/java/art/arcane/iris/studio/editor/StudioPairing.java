package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

/** The one Studio link of a server, and the rules for who may open it. */
public final class StudioPairing implements AutoCloseable {
    /** The hosted editor, opened on its connection form. */
    private static final URI SITE = URI.create("https://iris.volmitsoftware.com/#connect");

    /** What {@code /iris studio editor} was called with. */
    public record Request(String pack, boolean stop, boolean apply, boolean pregen) {
    }

    /** Whoever ran the command. */
    public interface Operator {
        /** The console of the server. Only it can grant writes. */
        boolean console();

        void tell(String message);

        /** Sends a message only this player can read. Clicking it copies {@code code}. */
        void offerCode(String message, String code);

        void offerSite(String message, URI site);
    }

    @FunctionalInterface
    interface Opener {
        StudioLink open(Path data, Path packs, String pack, StudioLink.Access access) throws IOException;
    }

    private final Opener opener;
    private StudioLink link;

    public StudioPairing(OpenStudios studios, ServerContent content) {
        this((data, packs, pack, access) -> StudioLink.start(data, packs, pack, access,
                IrisSettings.get().getStudio().getEditor(), studios, content, message -> IrisLogging.info("%s", message)));
    }

    StudioPairing(Opener opener) {
        this.opener = opener;
    }

    /** Closes the current link. The next {@link #run} can open another. */
    @Override public synchronized void close() {
        if (link != null) link.close();
        link = null;
    }

    public synchronized void run(Operator operator, Request request) {
        if (request.stop()) {
            close();
            operator.tell("Studio link closed.");
            return;
        }
        if (request.apply() && !operator.console()) {
            operator.tell("Only the local console can grant Apply.");
            return;
        }
        IrisPlatform server = IrisPlatforms.get();
        Path data = server.dataFolder().toPath();
        StudioLink.Access access = new StudioLink.Access(request.apply(), request.pregen());
        // A fixed port must be free before the next listener can bind it.
        close();
        try {
            link = opener.open(data, server.packsFolderNoCreate().toPath(), request.pack(), access);
        } catch (IllegalArgumentException settings) {
            operator.tell("Cannot pair Studio. " + settings.getMessage());
            return;
        } catch (IOException | IllegalStateException failure) {
            IrisLogging.reportError("Iris could not open a Studio link.", failure);
            operator.tell("Cannot pair Studio. Check the pack folder, studio.editor.port and the console.");
            return;
        }
        try {
            deliver(operator, data, request.pack(), access);
        } catch (IOException | RuntimeException failure) {
            close();
            IrisLogging.reportError("Iris could not deliver a Studio code.", failure);
            operator.tell("Could not deliver a private Studio code.");
        }
    }

    private void deliver(Operator operator, Path data, String pack, StudioLink.Access access) throws IOException {
        String terms = " (" + access.describe() + ", expires in 10 minutes)";
        if (!operator.console()) {
            operator.offerCode("Copy the Studio code for " + pack + terms, link.code());
            operator.offerSite("Open " + SITE, SITE);
            return;
        }
        Path file = data.toAbsolutePath().normalize().resolve(link.saveCode(data));
        operator.tell("Studio code for " + pack + " saved to " + file + terms + ". Address " + link.url() + ".");
    }
}
