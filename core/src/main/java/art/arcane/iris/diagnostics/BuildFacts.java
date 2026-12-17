package art.arcane.iris.diagnostics;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.simd.SimdSupport;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.v1X.NMSBinding1X;
import art.arcane.iris.world.safeguard.IrisSafeguard;
import art.arcane.iris.world.safeguard.Mode;
import art.arcane.volmlib.util.noise.FractalBillowSimplexNoise;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The build block: which jar runs, what it was built against, and what startup made of it. */
public final class BuildFacts {
    private static final String VOLMLIB_STAMP = "META-INF/volmit/volmlib.properties";
    private static final String LOCAL_VOLMLIB_SOURCE = "local";
    private static final int SHORT_COMMIT_LENGTH = 7;
    private static final String DIRTY_MARK = "+dirty";
    private static final String NATIVE_NOISE_STATUS_PREFIX = "native";
    private static final String SCALAR_SIMD = "scalar";
    private static final Pattern IRIS_JAR_NAME = Pattern.compile("(?i)iris\\b.*\\.jar");
    private static final int SETTINGS_SHOWN = 4;
    private static final int PACKS_SHOWN = 6;

    private BuildFacts() {
    }

    enum TerrainProvider {
        NATIVE,
        DISABLED,
        UNBOUND
    }

    enum PackOutcome {
        LOADABLE,
        WAITING,
        FAILED
    }

    record Jar(String path, Optional<Duration> age, List<String> otherIrisJars) {
    }

    record Natives(String noiseStatus, TerrainProvider terrain, String simd) {
    }

    record PackState(String name, PackOutcome outcome, int warnings) {
    }

    public static DiagnosticSection current(Predicate<PackValidationResult> awaitingExternalContent) {
        return DiagnosticSection.gather(title(BuildIdentity.current()), List.of(
                () -> currentJar().flatMap(BuildFacts::jar),
                () -> volmLibStamp().flatMap(BuildFacts::volmLib),
                () -> natives(currentNatives()),
                () -> settings(currentSettingChanges()),
                () -> checks(IrisSafeguard.asContext()),
                () -> packs(packStates(PackValidationRegistry.snapshot(), awaitingExternalContent))));
    }

    static String title(BuildIdentity build) {
        if (!build.channel().isDevelopment()) {
            return "Build " + build.commitLabel();
        }
        String title = "Dev build " + build.commitLabel();
        return build.hasBranch() ? title + " on " + build.branch() : title;
    }

    static Optional<DiagnosticFact> jar(Jar jar) {
        DiagnosticFact.Items items = new DiagnosticFact.Items().plain(jar.path());
        jar.age().ifPresent(age -> items.muted("deployed " + FactFormat.age(age) + " ago"));
        if (!jar.otherIrisJars().isEmpty()) {
            items.warning("also " + String.join(", ", jar.otherIrisJars()));
        }
        return items.fact("Jar");
    }

    static Optional<DiagnosticFact> volmLib(Properties stamp) {
        String source = stamp.getProperty("source");
        if (source == null || source.isBlank()) {
            return Optional.empty();
        }
        if (!LOCAL_VOLMLIB_SOURCE.equals(source)) {
            return new DiagnosticFact.Items().plain(source).fact("VolmLib");
        }
        String commit = stamp.getProperty("commit", "unknown");
        String shortCommit = commit.length() > SHORT_COMMIT_LENGTH ? commit.substring(0, SHORT_COMMIT_LENGTH) : commit;
        String dirtyMark = Boolean.parseBoolean(stamp.getProperty("dirty")) ? DIRTY_MARK : "";
        return new DiagnosticFact.Items().plain(LOCAL_VOLMLIB_SOURCE + " @ " + shortCommit + dirtyMark).fact("VolmLib");
    }

    static Optional<DiagnosticFact> natives(Natives natives) {
        boolean nativeNoise = natives.noiseStatus().startsWith(NATIVE_NOISE_STATUS_PREFIX);
        return new DiagnosticFact.Items()
                .flagged(nativeNoise ? "noise ok" : "noise " + natives.noiseStatus(), !nativeNoise)
                .flagged(terrainLabel(natives.terrain()), natives.terrain() != TerrainProvider.NATIVE)
                .flagged("SIMD " + natives.simd(), SCALAR_SIMD.equals(natives.simd()))
                .fact("Natives");
    }

    private static String terrainLabel(TerrainProvider terrain) {
        return switch (terrain) {
            case NATIVE -> "terrain ok";
            case DISABLED -> "terrain off";
            case UNBOUND -> "terrain failed";
        };
    }

    static Optional<DiagnosticFact> settings(Map<String, String> changes) {
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        if (changes.isEmpty()) {
            return items.muted("defaults").fact("Settings");
        }
        changes.entrySet().stream()
                .limit(SETTINGS_SHOWN)
                .forEach(change -> items.plain(change.getKey() + "=" + change.getValue()));
        int hidden = changes.size() - SETTINGS_SHOWN;
        if (hidden > 0) {
            items.muted("+" + hidden + " more");
        }
        return items.fact("Settings");
    }

    /** Every leaf of {@code current} that differs from {@code defaults}, keyed by its dotted path, in settings order. */
    static Map<String, String> settingChanges(JsonElement current, JsonElement defaults) {
        Map<String, String> changes = new LinkedHashMap<>();
        collectSettingChanges("", current, defaults, changes);
        return changes;
    }

    private static void collectSettingChanges(String path, JsonElement current, JsonElement defaults,
                                              Map<String, String> changes) {
        if (current == null || !current.isJsonObject()) {
            if (!Objects.equals(current, defaults)) {
                changes.put(path, settingValue(current));
            }
            return;
        }
        JsonObject defaultSection = defaults != null && defaults.isJsonObject() ? defaults.getAsJsonObject() : new JsonObject();
        for (Map.Entry<String, JsonElement> setting : current.getAsJsonObject().entrySet()) {
            String settingPath = path.isEmpty() ? setting.getKey() : path + "." + setting.getKey();
            collectSettingChanges(settingPath, setting.getValue(), defaultSection.get(setting.getKey()), changes);
        }
    }

    private static String settingValue(JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return "null";
        }
        return value.isJsonPrimitive() ? value.getAsString() : value.toString();
    }

    static Optional<DiagnosticFact> checks(Map<String, String> modeIdsByCheck) {
        Map<Mode, List<String>> checksByMode = new EnumMap<>(Mode.class);
        modeIdsByCheck.forEach((check, modeId) -> checksByMode
                .computeIfAbsent(Mode.valueOf(modeId.toUpperCase(Locale.ROOT)), ignored -> new ArrayList<>())
                .add(check));
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        checksByMode.forEach((mode, checks) -> {
            if (mode == Mode.STABLE) {
                items.plain(checks.size() + " ok");
                return;
            }
            String outcome = mode == Mode.WARNING ? " warn (" : " failed (";
            items.warning(checks.size() + outcome + String.join(", ", checks) + ")");
        });
        return items.fact("Checks");
    }

    static Optional<DiagnosticFact> packs(List<PackState> packs) {
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        if (packs.isEmpty()) {
            return items.muted("none").fact("Packs");
        }
        packs.stream().limit(PACKS_SHOWN).forEach(pack -> addPack(items, pack));
        int hidden = packs.size() - PACKS_SHOWN;
        if (hidden > 0) {
            items.muted("+" + hidden + " more");
        }
        return items.fact("Packs");
    }

    private static void addPack(DiagnosticFact.Items items, PackState pack) {
        switch (pack.outcome()) {
            case FAILED -> items.warning(pack.name() + " failed");
            case WAITING -> items.muted(pack.name() + " waiting");
            case LOADABLE -> {
                if (pack.warnings() == 0) {
                    items.plain(pack.name() + " ok");
                    return;
                }
                items.warning(pack.name() + " " + pack.warnings() + (pack.warnings() == 1 ? " warning" : " warnings"));
            }
        }
    }

    static List<PackState> packStates(Map<String, PackValidationResult> resultsByPack,
                                      Predicate<PackValidationResult> awaitingExternalContent) {
        List<PackState> states = new ArrayList<>(resultsByPack.size());
        new TreeMap<>(resultsByPack).forEach((pack, result) -> states.add(new PackState(pack,
                packOutcome(result, awaitingExternalContent), result.getWarnings().size())));
        return states;
    }

    private static PackOutcome packOutcome(PackValidationResult result, Predicate<PackValidationResult> awaitingExternalContent) {
        if (result.isLoadable()) {
            return PackOutcome.LOADABLE;
        }
        return awaitingExternalContent.test(result) ? PackOutcome.WAITING : PackOutcome.FAILED;
    }

    private static Optional<Jar> currentJar() {
        Optional<Path> runningJar = runningJar();
        if (runningJar.isEmpty()) {
            return Optional.empty();
        }
        Path jar = runningJar.get();
        return Optional.of(new Jar(serverRelative(jar), modificationAge(jar), otherIrisJars(jar)));
    }

    private static Optional<Path> runningJar() {
        try {
            CodeSource source = BuildFacts.class.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null) {
                return Optional.empty();
            }
            Path jar = Path.of(source.getLocation().toURI()).toAbsolutePath().normalize();
            return Files.isRegularFile(jar) ? Optional.of(jar) : Optional.empty();
        } catch (URISyntaxException unresolvable) {
            return Optional.empty();
        }
    }

    /** The server runs from its root folder, so the working directory is what paths are relative to. */
    private static String serverRelative(Path jar) {
        Path serverRoot = Path.of("").toAbsolutePath().normalize();
        Path shown = jar.startsWith(serverRoot) ? serverRoot.relativize(jar) : jar;
        return shown.toString().replace('\\', '/');
    }

    /** A plain copy resets the modification time, so this is when the jar was deployed rather than built. */
    private static Optional<Duration> modificationAge(Path jar) {
        try {
            Instant modified = Files.getLastModifiedTime(jar).toInstant();
            return Optional.of(Duration.between(modified, Instant.now()));
        } catch (IOException unreadable) {
            return Optional.empty();
        }
    }

    private static List<String> otherIrisJars(Path jar) {
        Path folder = jar.getParent();
        if (folder == null) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> !file.equals(jar) && Files.isRegularFile(file))
                    .map(file -> file.getFileName().toString())
                    .filter(name -> IRIS_JAR_NAME.matcher(name).matches())
                    .sorted()
                    .toList();
        } catch (IOException unreadable) {
            return List.of();
        }
    }

    private static Optional<Properties> volmLibStamp() {
        try (InputStream input = BuildFacts.class.getClassLoader().getResourceAsStream(VOLMLIB_STAMP)) {
            if (input == null) {
                return Optional.empty();
            }
            Properties stamp = new Properties();
            stamp.load(input);
            return Optional.of(stamp);
        } catch (IOException unreadable) {
            return Optional.empty();
        }
    }

    private static Natives currentNatives() {
        return new Natives(FractalBillowSimplexNoise.nativeBackendStatus(), currentTerrainProvider(), SimdSupport.shortStatus());
    }

    private static TerrainProvider currentTerrainProvider() {
        if (!INMS.isBound()) {
            return TerrainProvider.UNBOUND;
        }
        return INMS.get() instanceof NMSBinding1X ? TerrainProvider.DISABLED : TerrainProvider.NATIVE;
    }

    private static Map<String, String> currentSettingChanges() {
        Gson gson = new Gson();
        return settingChanges(gson.toJsonTree(IrisSettings.get()), gson.toJsonTree(new IrisSettings()));
    }
}
