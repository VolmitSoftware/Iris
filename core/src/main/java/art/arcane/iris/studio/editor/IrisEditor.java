package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.editor.DurableFiles;
import art.arcane.volmlib.util.editor.EditorProduct;
import art.arcane.volmlib.util.editor.service.EditorContext;
import art.arcane.volmlib.util.editor.service.EditorFolders;
import art.arcane.volmlib.util.editor.service.EditorHost;
import art.arcane.volmlib.util.editor.service.EditorPermissions;
import art.arcane.volmlib.util.editor.service.EditorScopes;
import art.arcane.volmlib.util.editor.service.EditorService;
import art.arcane.volmlib.util.editor.service.EditorSettingNames;
import art.arcane.volmlib.util.editor.service.EditorSpec;
import art.arcane.volmlib.util.editor.service.EditorWays;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** The way of Iris Studio into this server: a listener and a relay client while somebody is paired. */
public final class IrisEditor implements AutoCloseable {
    public static final String PAIR = "iris.editor.pair";
    public static final String COMMANDS = "iris.editor.commands";
    public static final String NOTIFY = "iris.editor.notify";

    static final EditorSpec<IrisEditorScope> SPEC = new EditorSpec<>(
            new EditorProduct("Iris", "irs_", "IRS1.", "/iris editor pair"), "editor",
            new EditorScopes<>(List.of(IrisEditorScope.values()), IrisEditorScope.READ, IrisEditorScope.APPLY_COMMANDS),
            new EditorPermissions(PAIR, COMMANDS), EditorSettingNames.json("iris.json", "editor"),
            new EditorFolders("packs", "pack folder names", "overworld", Pattern.compile("[a-z0-9_-]{1,64}")));

    private final EditorHost host;
    private final Supplier<IrisPlatform> platform;
    private final EditorService<IrisEditorScope> service;
    // The caller holds the lock of the settings, which logging may need while the editor changes over.
    private final Consumer<IrisSettings> follow = settings -> Thread.ofVirtual().name("Iris-editor-settings").start(this::follow);
    private boolean closed;

    /** {@code data} is the Iris folder. */
    public IrisEditor(EditorHost host, Path data, OpenStudios studios, ServerContent content) {
        this(host, data, IrisPlatforms::get, studios, content, Clock.systemUTC(), EditorWays.real(SPEC.product(), data, host));
    }

    IrisEditor(EditorHost host, Path data, Supplier<IrisPlatform> platform, OpenStudios studios, ServerContent content, Clock clock, EditorWays ways) {
        this.host = host;
        this.platform = platform;
        service = new EditorService<>(SPEC, data, host, IrisEditorSettings.read(IrisSettings.get().getEditor(), host::warn), DurableFiles::replace,
                (EditorContext<IrisEditorScope> context) -> new IrisEditorModule(context, platform, studios, content), clock, ways);
    }

    /** Opens the ways in when a pairing is left, and follows iris.json from now on. */
    public synchronized void start() {
        if (closed) {
            return;
        }
        IrisSettings.addSettingsListener(follow);
        try {
            UnfinishedChange.recover(platform.get().packsFolderNoCreate().toPath(), host);
        } catch (IOException | RuntimeException failure) {
            host.warn("What an unfinished change from Iris Studio left could not be deleted: " + failure.getMessage());
        }
        try {
            service.start();
        } catch (IOException | RuntimeException failure) {
            host.warn("The editor could not start: " + failure.getMessage());
        }
    }

    private synchronized void follow() {
        if (!closed) {
            service.settings(IrisEditorSettings.read(IrisSettings.get().getEditor(), host::warn));
        }
    }

    EditorService<IrisEditorScope> service() {
        return service;
    }

    /** The packs a pairing can name. */
    List<String> packs() throws IOException {
        return EditorSnapshot.all(platform.get().packsFolderNoCreate().toPath()).stream().map(EditorSnapshot::key).toList();
    }

    String commandsNeed() {
        return host.grantedBy(COMMANDS);
    }

    @Override
    public synchronized void close() {
        closed = true;
        IrisSettings.removeSettingsListener(follow);
        service.close();
    }
}
