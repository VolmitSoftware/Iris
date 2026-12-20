package art.arcane.iris.diagnostics;

import art.arcane.iris.BuildConstants;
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
import java.util.Set;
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
    private static final String DIRTY_MARK = "+dirty";
    private static final String NATIVE_NOISE_STATUS_PREFIX = "native";
    private static final String SCALAR_SIMD = "scalar";
    private static final Pattern IRIS_JAR_NAME = Pattern.compile("(?i)iris\\b.*\\.jar");
    private static final Set<String> SAFE_SETTINGS = Set.of(
            "general.strictContentKeys", "general.debug", "general.disableNMS", "general.autoIngestDatapacks",
            "general.autoImportDatapackStructures", "general.eagerRuntimeInjection", "general.adjustVanillaHeight",
            "world.globalPregenCache", "world.postLoadBlockUpdates", "performance.simdKernels",
            "performance.heapOccupancyTargetPercent", "performance.engineSVC.parallelism",
            "pregen.chunkLoadTimeoutSeconds", "pregen.moddedPregenInFlight", "pregen.saveIntervalMs",
            "generator.generationTransitionWidthBlocks", "studio.blendChanges");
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

    public static DiagnosticSection current(Predicate<PackValidationResult> awaitingExternalContent, boolean shared) {
        return DiagnosticSection.gather("Build", List.of(
                () -> revision(shared),
                () -> currentJar(shared).flatMap(BuildFacts::jar),
                () -> volmLibStamp().flatMap(BuildFacts::volmLib),
                () -> natives(currentNatives()),
                () -> settings(currentSettingChanges()),
                () -> checks(IrisSafeguard.asContext()),
                () -> packs(packStates(PackValidationRegistry.snapshot(), awaitingExternalContent))));
    }

    public static String revisionLabel() {
        String commit = BuildConstants.COMMIT;
        int length = commit.startsWith("source-") ? 15 : 8;
        return commit.substring(0, Math.min(commit.length(), length))
                + ("dirty".equals(BuildConstants.WORKTREE) ? "+dirty" : "");
    }

    public static String packSummary(Map<String, PackValidationResult> results, Set<String> waiting) {
        if (results.isEmpty()) {
            return "no validation results";
        }
        int healthy = 0;
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        for (PackState state : packStates(results, result -> waiting.contains(result.getPackName()))) {
            if (state.outcome() == PackOutcome.LOADABLE && state.warnings() == 0) {
                healthy++;
            } else {
                addPack(items, state);
            }
        }
        return items.plain(healthy + " clean").fact("Packs").orElseThrow().plainValue();
    }

    private static Optional<DiagnosticFact> revision(boolean shared) {
        DiagnosticFact.Items items = new DiagnosticFact.Items().plain(BuildConstants.COMMIT);
        if (!shared && !BuildConstants.BRANCH.isBlank()) {
            items.plain(BuildConstants.BRANCH);
        }
        items.flagged("worktree " + BuildConstants.WORKTREE, "dirty".equals(BuildConstants.WORKTREE));
        if ("production".equals(BuildConstants.ENVIRONMENT)) {
            items.plain("release");
        }
        return items.fact("Iris");
    }

    static Optional<DiagnosticFact> jar(Jar jar) {
        DiagnosticFact.Items items = new DiagnosticFact.Items().plain(jar.path());
        jar.age().ifPresent(age -> items.muted("modified " + FactFormat.age(age) + " ago"));
        if (!jar.otherIrisJars().isEmpty()) {
            items.warning("possible duplicates: " + String.join(", ", jar.otherIrisJars()));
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
        String dirtyMark = Boolean.parseBoolean(stamp.getProperty("dirty")) ? DIRTY_MARK : "";
        return new DiagnosticFact.Items().plain(LOCAL_VOLMLIB_SOURCE + " @ " + commit + dirtyMark).fact("VolmLib");
    }

    static Optional<DiagnosticFact> natives(Natives natives) {
        boolean nativeNoise = natives.noiseStatus().startsWith(NATIVE_NOISE_STATUS_PREFIX);
        return new DiagnosticFact.Items()
                .flagged(nativeNoise ? "native noise" : "Java noise", !nativeNoise)
                .flagged(terrainLabel(natives.terrain()), natives.terrain() != TerrainProvider.NATIVE)
                .flagged("SIMD " + natives.simd(), SCALAR_SIMD.equals(natives.simd()))
                .fact("Natives");
    }

    private static String terrainLabel(TerrainProvider terrain) {
        return switch (terrain) {
            case NATIVE -> "terrain ok";
            case DISABLED -> "terrain off";
            case UNBOUND -> "terrain unbound";
        };
    }

    static Optional<DiagnosticFact> settings(Map<String, String> changes) {
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        if (changes.isEmpty()) {
            return items.muted("no diagnostic overrides").fact("Settings");
        }
        changes.forEach((key, value) -> items.plain(key + "=" + value));
        return items.fact("Settings");
    }

    // Never include arbitrary strings, arrays, map keys, paths or unknown future settings.
    static Map<String, String> settingChanges(JsonElement current, JsonElement defaults) {
        Map<String, String> changes = new LinkedHashMap<>();
        collectSettingChanges("", current, defaults, changes);
        return changes;
    }

    private static void collectSettingChanges(String path, JsonElement current, JsonElement defaults,
                                              Map<String, String> changes) {
        if (current == null || !current.isJsonObject()) {
            if (SAFE_SETTINGS.contains(path) && current != null && current.isJsonPrimitive()
                    && (current.getAsJsonPrimitive().isBoolean() || current.getAsJsonPrimitive().isNumber())
                    && !current.equals(defaults)) {
                changes.put(path, current.getAsString());
            }
            return;
        }
        JsonObject defaultSection = defaults != null && defaults.isJsonObject() ? defaults.getAsJsonObject() : new JsonObject();
        for (Map.Entry<String, JsonElement> setting : current.getAsJsonObject().entrySet()) {
            String settingPath = path.isEmpty() ? setting.getKey() : path + "." + setting.getKey();
            collectSettingChanges(settingPath, setting.getValue(), defaultSection.get(setting.getKey()), changes);
        }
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
        int healthy = 0;
        for (PackState pack : packs) {
            if (pack.outcome() == PackOutcome.LOADABLE && pack.warnings() == 0 && ++healthy > PACKS_SHOWN) {
                continue;
            }
            addPack(items, pack);
        }
        int hidden = healthy - PACKS_SHOWN;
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

    private static Optional<Jar> currentJar(boolean shared) {
        Optional<Path> runningJar = runningJar();
        if (runningJar.isEmpty()) {
            return Optional.empty();
        }
        Path jar = runningJar.get();
        return Optional.of(new Jar(shared ? jar.getFileName().toString() : serverRelative(jar), modificationAge(jar), otherIrisJars(jar)));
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

    static List<String> otherIrisJars(Path jar) {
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
