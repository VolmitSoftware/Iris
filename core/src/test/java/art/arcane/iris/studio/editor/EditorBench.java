package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.DurableFiles;
import art.arcane.volmlib.util.editor.EditorIdentity;
import art.arcane.volmlib.util.editor.EditorRefusal;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.ListenerSettings;
import art.arcane.volmlib.util.editor.relay.RelaySettings;
import art.arcane.volmlib.util.editor.service.EditorContext;
import art.arcane.volmlib.util.editor.service.EditorHost;
import art.arcane.volmlib.util.editor.service.EditorServiceSettings;
import art.arcane.volmlib.util.editor.service.EditorWays;
import art.arcane.volmlib.util.editor.transport.EditorEventSink;
import art.arcane.volmlib.util.editor.transport.EditorRequestHandler;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/** The files of the contract, a server that records what it is told, and an editor without a socket. */
final class EditorBench {
    static final UUID COOPER = UUID.fromString("0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10");
    private static final Path FIXTURES = Path.of("src/test/resources/editor");

    private EditorBench() {
    }

    /** {@code editor/<name>.json}, which Iris Studio tests against too. */
    static JsonObject fixture(String name) throws IOException {
        try (InputStream in = EditorBench.class.getResourceAsStream("/editor/" + name + ".json")) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    /** The pack of the fixtures, installed below {@code packs}. Its files are old enough to be known by their time. */
    static EditorSnapshot pineCoast(Path packs) throws IOException {
        try (Stream<Path> files = Files.walk(FIXTURES.resolve("pine-coast"))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path target = packs.resolve(FIXTURES.relativize(file).toString());
                Files.createDirectories(target.getParent());
                Files.copy(file, target);
            }
        }
        age(packs.resolve("pine-coast"));
        return EditorSnapshot.find(packs, "pine-coast").orElseThrow();
    }

    static void age(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Files.setLastModifiedTime(file, FileTime.from(Instant.now().minusSeconds(3600)));
            }
        }
    }

    static void write(EditorSnapshot pack, String name, String text) throws IOException {
        Path file = pack.root().resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static JsonObject json(String text) {
        return JsonParser.parseString(text.replace('\'', '"')).getAsJsonObject();
    }

    static void until(String what, BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            Thread.sleep(5);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    static final class Time extends Clock {
        volatile Instant now = Instant.now();

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void pass(Duration time) {
            now = now.plus(time);
        }
    }

    static final class Host implements EditorHost {
        final List<String> logs = new CopyOnWriteArrayList<>();
        final List<String> warnings = new CopyOnWriteArrayList<>();
        final List<String> notices = new CopyOnWriteArrayList<>();
        final Map<String, Admin> permissions = new ConcurrentHashMap<>();

        @Override
        public String platform() {
            return "paper";
        }

        @Override
        public String minecraftVersion() {
            return "26.3";
        }

        @Override
        public String version() {
            return "5.0.0";
        }

        @Override
        public String serverName() {
            return "Twin Peaks";
        }

        @Override
        public String playerName(UUID player) {
            return "Cooper";
        }

        @Override
        public void log(String line) {
            logs.add(line);
        }

        @Override
        public void warn(String line) {
            warnings.add(line);
        }

        @Override
        public void permission(UUID player, String node, Consumer<Admin> result) {
            result.accept(permissions.getOrDefault(node, Admin.ADMIN));
        }

        @Override
        public void notice(Optional<UUID> player, String line) {
            notices.add(line);
        }
    }

    /** Ways that record what was asked and open nothing. */
    static final class Ways implements EditorWays {
        final List<String> calls = new CopyOnWriteArrayList<>();
        volatile EditorRequestHandler handler;

        @Override
        public Listener listen(ListenerSettings settings, EditorRequestHandler requests) {
            calls.add("listen " + settings.port());
            handler = requests;
            return new Listener() {
                @Override
                public int port() {
                    return settings.port();
                }

                @Override
                public String describe() {
                    return "listener";
                }

                @Override
                public void settings(ListenerSettings next) {
                    calls.add("settings");
                }

                @Override
                public void close() {
                    calls.add("closed");
                }
            };
        }

        @Override
        public Relay dial(RelaySettings settings, EditorIdentity identity, EditorRequestHandler requests) {
            calls.add("dial " + settings.url());
            handler = requests;
            return new Relay() {
                @Override
                public boolean isRegistered() {
                    return true;
                }

                @Override
                public Optional<String> unreachableReason() {
                    return Optional.empty();
                }

                @Override
                public void close() {
                    calls.add("hung up");
                }
            };
        }
    }

    static final class Sink implements EditorEventSink {
        final List<JsonObject> frames = new CopyOnWriteArrayList<>();
        volatile boolean closed;

        @Override
        public boolean send(JsonObject event) {
            return !closed && frames.add(event);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    /** The editor's state in a folder, with work done at once and timers run by the test. */
    static final class Desk {
        final Time clock = new Time();
        final Host host = new Host();
        final List<Runnable> timers = new CopyOnWriteArrayList<>();
        final EditorContext<IrisEditorScope> context;

        Desk(Path data) throws IOException {
            EditorServiceSettings settings = IrisEditorSettings.read(null, host::warn);
            context = new EditorContext<>(IrisEditor.SPEC, host, data, settings, DurableFiles::replace, clock, Runnable::run, (delay, task) -> timers.add(task));
        }

        EditorTokens.Token<IrisEditorScope> pair(List<String> packs, IrisEditorScope... scopes) throws IOException {
            EditorTokens.Pairing<IrisEditorScope> link = context.tokens().pair(new EditorTokens.Grant<>("laptop", Optional.of(COOPER), List.of(scopes), packs, Duration.ofDays(7)));
            try {
                return context.tokens().exchange(link.tokenId(), link.secret(), Optional.of("Chrome on macOS")).getValue();
            } catch (EditorRefusal refused) {
                throw new AssertionError(refused);
            }
        }
    }
}
