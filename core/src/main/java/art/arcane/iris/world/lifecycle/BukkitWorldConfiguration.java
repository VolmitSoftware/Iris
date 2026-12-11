package art.arcane.iris.world.lifecycle;

import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.WorldSlotKey;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.world.history.GenerationHistoryPaths;
import art.arcane.iris.world.safeguard.GenerationRefusalNotice;
import org.bukkit.NamespacedKey;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class BukkitWorldConfiguration {
    private static final Object MUTATION_LOCK = new Object();
    private static final List<NamespacedKey> VANILLA_SLOTS = List.of(
            NamespacedKey.minecraft("overworld"),
            NamespacedKey.minecraft("the_nether"),
            NamespacedKey.minecraft("the_end"));

    private BukkitWorldConfiguration() {
    }

    public static Registration register(WorldGeneratorStore store, String worldName, String dimension, Long seed)
            throws IOException {
        Objects.requireNonNull(store, "store");
        String requiredWorldName = requireWorldName(worldName);
        String requiredDimension = requireName(dimension, "Dimension");
        Long storedSeed = storedSeed(store, seed);
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = store.load();
            Map<String, Object> worlds = document.requireWorlds();
            Object existing = worlds.get(requiredWorldName);
            String generator = "Iris:" + requiredDimension;
            if (existing != null) {
                WorldGeneratorSnapshot current = snapshot(document, requiredWorldName);
                if (!generator.equals(current.generator()) || !Objects.equals(storedSeed, current.seed())) {
                    throw new IOException(store.fileName() + " already contains a different definition for world \""
                            + requiredWorldName + "\".");
                }
                return Registration.UNCHANGED;
            }

            Map<String, Object> created = new LinkedHashMap<>();
            created.put("generator", generator);
            if (storedSeed != null) {
                created.put("seed", storedSeed);
            }
            worlds.put(requiredWorldName, created);
            document.save(false);
            return Registration.CREATED;
        }
    }

    public static WorldGeneratorSnapshot snapshot(WorldGeneratorStore store, String worldName) throws IOException {
        Objects.requireNonNull(store, "store");
        String requiredWorldName = requireWorldName(worldName);
        synchronized (MUTATION_LOCK) {
            return snapshot(store.load(), requiredWorldName);
        }
    }

    /**
     * The generator string configured for one world, or null when the world has none.
     */
    public static String configuredGenerator(WorldGeneratorStore store, String worldName) throws IOException {
        Objects.requireNonNull(store, "store");
        synchronized (MUTATION_LOCK) {
            Map<String, Object> worlds = store.loadIfPresent().worlds();
            Object world = worlds == null ? null : worlds.get(worldName);
            return world instanceof Map<?, ?> section && section.get("generator") instanceof String generator
                    ? generator
                    : null;
        }
    }

    public static Long configuredSeed(WorldGeneratorStore store, String worldName) throws IOException {
        Objects.requireNonNull(store, "store");
        synchronized (MUTATION_LOCK) {
            Map<String, Object> worlds = store.loadIfPresent().worlds();
            Object world = worlds == null ? null : worlds.get(worldName);
            return world instanceof Map<?, ?> section && section.get("seed") instanceof Number seed
                    ? seed.longValue()
                    : null;
        }
    }

    /**
     * Every configured world that names a generator, in file order, mapped to its generator string.
     */
    public static Map<String, String> readConfiguredGenerators(WorldGeneratorStore store) throws IOException {
        Objects.requireNonNull(store, "store");
        synchronized (MUTATION_LOCK) {
            Map<String, Object> worlds = store.loadIfPresent().worlds();
            Map<String, String> generators = new LinkedHashMap<>();
            if (worlds == null) {
                return generators;
            }
            for (Map.Entry<String, Object> entry : worlds.entrySet()) {
                if (entry.getValue() instanceof Map<?, ?> world && world.get("generator") instanceof String generator) {
                    generators.put(entry.getKey(), generator);
                }
            }
            return generators;
        }
    }

    public static List<IrisGeneratorBinding> readIrisGeneratorBindings(
            WorldGeneratorStore store,
            String levelName,
            Path levelRoot
    ) throws IOException {
        WorldGeneratorStore requiredStore = Objects.requireNonNull(store, "store");
        String requiredLevelName = requireName(levelName, "Level name");
        Path requiredLevelRoot = Objects.requireNonNull(levelRoot, "levelRoot")
                .toAbsolutePath()
                .normalize();
        synchronized (MUTATION_LOCK) {
            Map<WorldSlotKey, IrisGeneratorBinding> bindings = new LinkedHashMap<>();
            for (IrisWorldCandidate candidate : readIrisWorldCandidates(
                    requiredStore.loadIfPresent(),
                    requiredLevelName
            )) {
                String configuredName = candidate.configuredWorldName();
                Path worldContainer = requiredLevelRoot.getParent();
                if (worldContainer == null) {
                    throw new IOException("Selected level root has no world container: " + requiredLevelRoot);
                }
                boolean storagePresent;
                try {
                    storagePresent = IrisWorldStorage.frozenDimensionRoot(
                            worldContainer.toFile(),
                            requiredLevelRoot.toFile(),
                            configuredName,
                            candidate.worldKey()
                    ).isPresent();
                } catch (IllegalStateException failure) {
                    storagePresent = false;
                }
                if (!storagePresent) {
                    MissingWorldStorageLog.warnOnce(
                            configuredName,
                            expectedDimensionRoot(requiredLevelRoot, candidate.worldKey()));
                    continue;
                }
                String dimension = selectedIrisDimension(requiredStore, candidate.configuredGenerator(), configuredName);
                WorldSlotKey worldKey = new WorldSlotKey(
                        candidate.worldKey().getNamespace(),
                        candidate.worldKey().getKey()
                );
                IrisGeneratorBinding binding = new IrisGeneratorBinding(configuredName, worldKey, dimension);
                IrisGeneratorBinding previous = bindings.putIfAbsent(worldKey, binding);
                if (previous != null) {
                    throw new IOException(requiredStore.fileName() + " maps both \"" + previous.configuredWorldName()
                            + "\" and \"" + configuredName + "\" to " + worldKey + ".");
                }
            }
            return List.copyOf(bindings.values());
        }
    }

    /**
     * Classifies the world storage behind every Iris entry in the world generator store, and behind every vanilla
     * slot of the level that holds an Iris world, bound or not.
     * <p>
     * {@link #readIrisGeneratorBindings} answers "which worlds can Iris bind", which deliberately drops
     * anything without storage. Startup needs the opposite view: a world whose folder is on disk but whose
     * frozen pack snapshot is gone still gets loaded by the server, and if Iris cannot supply a generator
     * for it the server writes vanilla terrain into Iris region files. That state has to be found before
     * any level loads, so it is reported here rather than discovered at world-generation time.
     */
    public static List<IrisWorldStorageEntry> auditIrisWorldStorage(
            WorldGeneratorStore store,
            String levelName,
            Path levelRoot
    ) throws IOException {
        WorldGeneratorStore requiredStore = Objects.requireNonNull(store, "store");
        String requiredLevelName = requireName(levelName, "Level name");
        Path requiredLevelRoot = Objects.requireNonNull(levelRoot, "levelRoot")
                .toAbsolutePath()
                .normalize();
        Path worldContainer = requiredLevelRoot.getParent();
        if (worldContainer == null) {
            throw new IOException("Selected level root has no world container: " + requiredLevelRoot);
        }
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = requiredStore.loadIfPresent();
            List<IrisWorldStorageEntry> entries = new ArrayList<>();
            for (IrisWorldCandidate candidate : readIrisWorldCandidates(document, requiredLevelName)) {
                entries.add(classifyStorage(worldContainer, requiredLevelRoot, candidate));
            }
            Map<String, Object> worlds = document.worlds();
            for (NamespacedKey vanillaSlot : VANILLA_SLOTS) {
                Path dimensionRoot = expectedDimensionRoot(requiredLevelRoot, vanillaSlot);
                if (!IrisWorldStorage.holdsIrisContent(dimensionRoot)) {
                    continue;
                }
                String configuredName = IrisWorldStorage.configuredWorldName(vanillaSlot, requiredLevelName);
                Object world = worlds == null ? null : worlds.get(configuredName);
                if (world instanceof Map<?, ?> section
                        && section.get("generator") instanceof String generator
                        && isIrisGenerator(generator.trim())) {
                    entries.add(classifyStorage(worldContainer, requiredLevelRoot,
                            new IrisWorldCandidate(configuredName, vanillaSlot, generator.trim())));
                } else {
                    entries.add(new IrisWorldStorageEntry(configuredName,
                            new WorldSlotKey(vanillaSlot.getNamespace(), vanillaSlot.getKey()), dimensionRoot,
                            IrisWorldStorageState.UNBOUND,
                            requiredStore.fileName() + " does not name Iris as its generator"));
                }
            }
            return List.copyOf(entries);
        }
    }

    private static IrisWorldStorageEntry classifyStorage(
            Path worldContainer,
            Path levelRoot,
            IrisWorldCandidate candidate
    ) {
        String configuredName = candidate.configuredWorldName();
        NamespacedKey worldKey = candidate.worldKey();
        WorldSlotKey slotKey = new WorldSlotKey(worldKey.getNamespace(), worldKey.getKey());
        Path expectedRoot = expectedDimensionRoot(levelRoot, worldKey);
        File dimensionRoot;
        try {
            dimensionRoot = IrisWorldStorage.frozenDimensionRoot(
                    worldContainer.toFile(),
                    levelRoot.toFile(),
                    configuredName,
                    worldKey
            ).orElse(null);
        } catch (IllegalStateException unusable) {
            // The server only loads a level it can see as a directory, so an entry with no directory at
            // either candidate path is an orphan, not a world that is about to generate.
            return hasDimensionDirectory(worldContainer, levelRoot, configuredName, worldKey)
                    ? new IrisWorldStorageEntry(configuredName, slotKey, expectedRoot,
                    IrisWorldStorageState.UNUSABLE, unusable.getMessage())
                    : new IrisWorldStorageEntry(configuredName, slotKey, expectedRoot,
                    IrisWorldStorageState.MISSING, null);
        }
        if (dimensionRoot == null) {
            return new IrisWorldStorageEntry(configuredName, slotKey, expectedRoot,
                    IrisWorldStorageState.MISSING, null);
        }
        Path resolvedRoot = dimensionRoot.toPath().toAbsolutePath().normalize();
        try {
            IrisWorldStorage.requireActiveGenerationPackRoot(dimensionRoot);
        } catch (IllegalStateException unusablePack) {
            GenerationHistoryPaths historyPaths = GenerationHistoryPaths.forDimension(resolvedRoot);
            boolean generationHistoryExists = Files.exists(
                    historyPaths.generationRoot(),
                    LinkOption.NOFOLLOW_LINKS
            ) || Files.isSymbolicLink(historyPaths.generationRoot());
            boolean adoptableLegacyPack = !generationHistoryExists
                    && Files.isDirectory(historyPaths.legacyPackRoot(), LinkOption.NOFOLLOW_LINKS)
                    && !Files.isSymbolicLink(historyPaths.legacyPackRoot());
            if (adoptableLegacyPack) {
                return new IrisWorldStorageEntry(configuredName, slotKey, resolvedRoot,
                        IrisWorldStorageState.PRESENT, null);
            }
            // Only a folder that owns something can be corrupted by a vanilla generator writing into it.
            return new IrisWorldStorageEntry(configuredName, slotKey, resolvedRoot,
                    hasWorldData(resolvedRoot)
                            ? IrisWorldStorageState.UNUSABLE
                            : IrisWorldStorageState.EMPTY,
                    describe(unusablePack));
        }
        return new IrisWorldStorageEntry(configuredName, slotKey, resolvedRoot,
                IrisWorldStorageState.PRESENT, null);
    }

    /**
     * The cause chain on one line: why a history cannot be read sits below the failure that names the world.
     */
    private static String describe(Throwable failure) {
        return GenerationRefusalNotice.causes(failure).stream()
                .map((String cause) -> cause.lines().findFirst().orElse(cause))
                .collect(Collectors.joining("; "));
    }

    /**
     * True when the world folder holds something a vanilla generator could overwrite: an {@code iris/}
     * directory marking it as an Iris world whose pack snapshot broke, or stored chunk data.
     * <p>
     * Deleting a loaded world's folder and letting the server save the level back recreates a small
     * {@code data/} skeleton with no regions and no {@code iris/} directory. That husk owns nothing, so
     * refusing to boot over it only strands the server behind a manual delete.
     */
    private static boolean hasWorldData(Path worldRoot) {
        if (Files.isDirectory(worldRoot.resolve("iris"), LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        for (String directory : new String[]{
                "region", "entities", "poi", IrisEngineMantle.STORAGE_FOLDER_NAME
        }) {
            if (hasEntries(worldRoot.resolve(directory))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasEntries(Path directory) {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.findAny().isPresent();
        } catch (IOException unreadable) {
            // An unreadable directory is not proof that there is nothing to lose.
            return true;
        }
    }

    private static boolean hasDimensionDirectory(
            Path worldContainer,
            Path levelRoot,
            String configuredWorldName,
            NamespacedKey worldKey
    ) {
        if (occupiesDimensionPath(levelRoot, expectedDimensionRoot(levelRoot, worldKey))) {
            return true;
        }
        Path configuredLevelRoot = worldContainer.resolve(configuredWorldName).normalize();
        return occupiesDimensionPath(configuredLevelRoot, expectedDimensionRoot(configuredLevelRoot, worldKey));
    }

    /**
     * True when something the server could load sits at the dimension path: a real directory, or a symbolic
     * link on any segment below the level root.
     * <p>
     * {@link IrisWorldStorage} refuses to resolve through a link, so a linked path is storage Iris cannot use,
     * not storage that is not there. Calling it missing tells the operator to restore a folder that is already
     * present and leaves whatever the link points at open to a vanilla generator.
     */
    private static boolean occupiesDimensionPath(Path levelRoot, Path dimensionRoot) {
        Path root = levelRoot.toAbsolutePath().normalize();
        Path target = dimensionRoot.toAbsolutePath().normalize();
        if (!target.startsWith(root) || target.equals(root)) {
            return Files.isSymbolicLink(target) || Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS);
        }

        Path current = root;
        for (Path segment : root.relativize(target)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) {
                return true;
            }
        }
        return Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS);
    }

    private static Path expectedDimensionRoot(Path levelRoot, NamespacedKey worldKey) {
        return levelRoot.toAbsolutePath()
                .normalize()
                .resolve("dimensions")
                .resolve(worldKey.getNamespace())
                .resolve(worldKey.getKey())
                .normalize();
    }

    /**
     * Every canonical Iris entry in the world generator store, in configured-name order, before any storage is
     * inspected. Malformed entries throw; entries that are not Iris', or whose name is not the canonical startup
     * name for their key, are dropped.
     */
    private static List<IrisWorldCandidate> readIrisWorldCandidates(
            WorldGeneratorStore.Document document,
            String levelName
    ) throws IOException {
        WorldGeneratorStore store = document.store();
        if (document.malformed()) {
            throw new IOException(store.fileName() + " " + store.sectionKey() + " entry is not a section.");
        }
        Map<String, Object> worlds = document.worlds();
        if (worlds == null) {
            return List.of();
        }

        List<String> configuredNames = new ArrayList<>(worlds.keySet());
        configuredNames.sort(Comparator.naturalOrder());
        List<IrisWorldCandidate> candidates = new ArrayList<>(configuredNames.size());
        for (String configuredName : configuredNames) {
            Object rawWorld = worlds.get(configuredName);
            if (rawWorld != null && !(rawWorld instanceof Map<?, ?>)) {
                throw new IOException(store.fileName() + " world entry \"" + configuredName + "\" is not a section.");
            }
            if (!(rawWorld instanceof Map<?, ?> world) || !world.containsKey("generator")) {
                continue;
            }
            if (!(world.get("generator") instanceof String generator)) {
                throw new IOException(store.fileName() + " generator for world \"" + configuredName
                        + "\" is not a string.");
            }
            String configuredGenerator = generator.trim();
            if (!isIrisGenerator(configuredGenerator)) {
                continue;
            }

            NamespacedKey namespacedKey;
            try {
                namespacedKey = IrisWorldStorage.keyFromConfiguredWorldName(configuredName, levelName);
            } catch (IllegalArgumentException failure) {
                throw new IOException(store.fileName() + " contains an invalid Iris world name \""
                        + configuredName + "\".", failure);
            }
            if (!"iris".equals(namespacedKey.getNamespace())) {
                continue;
            }
            if (!configuredName.equals(IrisWorldStorage.configuredWorldName(namespacedKey, levelName))) {
                continue;
            }
            candidates.add(new IrisWorldCandidate(configuredName, namespacedKey, configuredGenerator));
        }
        return candidates;
    }

    /**
     * True when a world the server loads names Iris as its generator: the level's overworld, nether or end, or a
     * world whose dimension folder exists. CraftServer asks a plugin for a generator only for worlds it creates,
     * so these are the ones a disabled Iris would hand to vanilla; an entry for a world that is never created is
     * not.
     */
    public static boolean configuresLoadingIrisWorld(WorldGeneratorStore store, Path levelRoot) throws IOException {
        WorldGeneratorStore requiredStore = Objects.requireNonNull(store, "store");
        Path root = Objects.requireNonNull(levelRoot, "levelRoot").toAbsolutePath().normalize();
        Path levelName = root.getFileName();
        Path worldContainer = root.getParent();
        if (levelName == null || worldContainer == null) {
            throw new IOException("Selected level root has no world container: " + root);
        }
        synchronized (MUTATION_LOCK) {
            Map<String, Object> worlds = requiredStore.loadIfPresent().worlds();
            if (worlds == null) {
                return false;
            }
            for (Map.Entry<String, Object> entry : worlds.entrySet()) {
                if (entry.getValue() instanceof Map<?, ?> world
                        && world.get("generator") instanceof String generator
                        && isIrisGenerator(generator.trim())
                        && loadsAtStartup(worldContainer, root, levelName.toString(), entry.getKey())) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean loadsAtStartup(Path worldContainer, Path levelRoot, String levelName, String worldName) {
        if (worldName.equals(levelName)
                || worldName.equals(levelName + "_nether")
                || worldName.equals(levelName + "_the_end")) {
            return true;
        }
        NamespacedKey worldKey;
        try {
            worldKey = IrisWorldStorage.keyFromConfiguredWorldName(worldName, levelName);
        } catch (IllegalArgumentException unmappable) {
            return false;
        }
        return hasDimensionDirectory(worldContainer, levelRoot, worldName, worldKey);
    }

    private static boolean isIrisGenerator(String configuredGenerator) {
        return configuredGenerator.equalsIgnoreCase("Iris")
                || configuredGenerator.regionMatches(true, 0, "Iris:", 0, 5);
    }

    public static GeneratorReplacement replaceIfMatching(
            WorldGeneratorStore store,
            String worldName,
            WorldGeneratorSnapshot expected,
            String dimension,
            Long seed
    ) throws IOException {
        Objects.requireNonNull(store, "store");
        String requiredWorldName = requireWorldName(worldName);
        WorldGeneratorSnapshot requiredExpected = Objects.requireNonNull(expected, "expected");
        String requiredDimension = requireName(dimension, "Dimension");
        WorldGeneratorSnapshot replacement = WorldGeneratorSnapshot.configured(requiredDimension, storedSeed(store, seed));
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = store.load();
            WorldGeneratorSnapshot current = snapshot(document, requiredWorldName);
            if (!current.matchesGeneratorAndSeed(requiredExpected)) {
                return new GeneratorReplacement(false, current, replacement);
            }
            apply(document, requiredWorldName, replacement);
            document.save(true);
            return new GeneratorReplacement(true, current, replacement);
        }
    }

    public static boolean restoreIfMatching(
            WorldGeneratorStore store,
            String worldName,
            WorldGeneratorSnapshot expectedCurrent,
            WorldGeneratorSnapshot restoration
    ) throws IOException {
        Objects.requireNonNull(store, "store");
        String requiredWorldName = requireWorldName(worldName);
        WorldGeneratorSnapshot requiredExpected = Objects.requireNonNull(expectedCurrent, "expectedCurrent");
        WorldGeneratorSnapshot requiredRestoration = Objects.requireNonNull(restoration, "restoration");
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = store.load();
            WorldGeneratorSnapshot current = snapshot(document, requiredWorldName);
            if (!current.matchesGeneratorAndSeed(requiredExpected)) {
                return false;
            }
            apply(document, requiredWorldName, requiredRestoration);
            document.save(true);
            return true;
        }
    }

    public static boolean remove(WorldGeneratorStore store, String worldName) throws IOException {
        Objects.requireNonNull(store, "store");
        String requiredWorldName = requireWorldName(worldName);
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = store.load();
            Map<String, Object> worlds = document.worlds();
            if (worlds == null || worlds.get(requiredWorldName) == null) {
                return false;
            }

            worlds.remove(requiredWorldName);
            document.dropEmptyWorlds();
            document.save(false);
            return true;
        }
    }

    public static boolean removeIfMatching(
            WorldGeneratorStore store,
            String worldName,
            String dimension,
            Long seed
    ) throws IOException {
        Objects.requireNonNull(store, "store");
        String requiredWorldName = requireWorldName(worldName);
        String requiredDimension = requireName(dimension, "Dimension");
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = store.load();
            Map<String, Object> worlds = document.worlds();
            if (worlds == null || !(worlds.get(requiredWorldName) instanceof Map<?, ?>)) {
                return false;
            }
            WorldGeneratorSnapshot current = snapshot(document, requiredWorldName);
            if (!("Iris:" + requiredDimension).equals(current.generator())
                    || !Objects.equals(storedSeed(store, seed), current.seed())) {
                return false;
            }

            worlds.remove(requiredWorldName);
            document.dropEmptyWorlds();
            document.save(false);
            return true;
        }
    }

    public static int removeMatching(WorldGeneratorStore store, Predicate<String> matcher) throws IOException {
        Objects.requireNonNull(store, "store");
        Predicate<String> requiredMatcher = Objects.requireNonNull(matcher, "matcher");
        synchronized (MUTATION_LOCK) {
            WorldGeneratorStore.Document document = store.load();
            Map<String, Object> worlds = document.worlds();
            if (worlds == null) {
                return 0;
            }

            int removed = 0;
            for (String worldName : new ArrayList<>(worlds.keySet())) {
                if (!requiredMatcher.test(worldName)) {
                    continue;
                }
                worlds.remove(worldName);
                removed++;
            }
            if (removed == 0) {
                return 0;
            }
            document.dropEmptyWorlds();
            document.save(false);
            return removed;
        }
    }

    /**
     * The entry {@link #replaceIfMatching} writes for this dimension and seed, as this store keeps it.
     */
    public static WorldGeneratorSnapshot configuredSnapshot(WorldGeneratorStore store, String dimension, Long seed) {
        return WorldGeneratorSnapshot.configured(
                requireName(dimension, "Dimension"),
                storedSeed(Objects.requireNonNull(store, "store"), seed));
    }

    private static Long storedSeed(WorldGeneratorStore store, Long seed) {
        return store.persistsSeed() ? seed : null;
    }

    private static WorldGeneratorSnapshot snapshot(
            WorldGeneratorStore.Document document,
            String worldName
    ) throws IOException {
        WorldGeneratorStore store = document.store();
        if (document.malformed()) {
            throw new IOException(store.fileName() + " " + store.sectionKey()
                    + " entry is not a section and was not changed.");
        }
        Map<String, Object> worlds = document.worlds();
        if (worlds == null) {
            return WorldGeneratorSnapshot.absent();
        }

        Object rawWorld = worlds.get(worldName);
        if (rawWorld != null && !(rawWorld instanceof Map<?, ?>)) {
            throw new IOException(store.fileName() + " world entry \"" + worldName
                    + "\" is not a section and was not changed.");
        }
        if (!(rawWorld instanceof Map<?, ?> world)) {
            return WorldGeneratorSnapshot.absentWorld(true);
        }

        boolean generatorPresent = world.containsKey("generator");
        String generator = null;
        if (generatorPresent) {
            if (!(world.get("generator") instanceof String generatorValue)) {
                throw new IOException(store.fileName() + " generator for world \"" + worldName
                        + "\" is not a string and was not changed.");
            }
            generator = generatorValue;
        }

        boolean seedPresent = world.containsKey("seed");
        Long seed = null;
        if (seedPresent) {
            Object rawSeed = world.get("seed");
            if (!(rawSeed instanceof Byte
                    || rawSeed instanceof Short
                    || rawSeed instanceof Integer
                    || rawSeed instanceof Long)) {
                throw new IOException(store.fileName() + " seed for world \"" + worldName
                        + "\" is not an integer and was not changed.");
            }
            seed = ((Number) rawSeed).longValue();
        }

        return new WorldGeneratorSnapshot(
                true,
                true,
                generatorPresent,
                generator,
                seedPresent,
                seed
        );
    }

    private static void apply(
            WorldGeneratorStore.Document document,
            String worldName,
            WorldGeneratorSnapshot snapshot
    ) throws IOException {
        WorldGeneratorStore store = document.store();
        Map<String, Object> worlds = document.requireWorlds();
        Object rawWorld = worlds.get(worldName);
        if (rawWorld != null && !(rawWorld instanceof Map<?, ?>)) {
            throw new IOException(store.fileName() + " world entry \"" + worldName
                    + "\" is not a section and was not changed.");
        }
        Map<String, Object> world = new LinkedHashMap<>();
        if (rawWorld instanceof Map<?, ?> existing) {
            existing.forEach((Object key, Object value) -> world.put(String.valueOf(key), value));
        }

        if (snapshot.generatorPresent()) {
            world.put("generator", snapshot.generator());
        } else {
            world.remove("generator");
        }
        if (snapshot.seedPresent() && store.persistsSeed()) {
            world.put("seed", snapshot.seed());
        } else {
            world.remove("seed");
        }
        if (!snapshot.worldSectionPresent() && world.isEmpty()) {
            worlds.remove(worldName);
        } else {
            worlds.put(worldName, world);
        }
        if (!snapshot.worldsSectionPresent()) {
            document.dropEmptyWorlds();
        }
    }

    private static String requireWorldName(String value) {
        String worldName = requireName(value, "World name");
        if (!worldName.matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("World name must contain only lowercase letters, numbers, underscores, or hyphens.");
        }
        return worldName;
    }

    private static String requireName(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " cannot be empty.");
        }
        return value.trim();
    }

    private static String selectedIrisDimension(
            WorldGeneratorStore store,
            String configuredGenerator,
            String worldName
    ) throws IOException {
        if (configuredGenerator.equalsIgnoreCase("Iris")) {
            throw new IOException(store.fileName() + " Iris generator for custom world \"" + worldName
                    + "\" must select a dimension with Iris:<dimension>.");
        }
        String dimension = configuredGenerator.substring(5).trim();
        if (dimension.isEmpty()) {
            throw new IOException(store.fileName() + " Iris generator for world \"" + worldName
                    + "\" does not select a dimension.");
        }
        return dimension;
    }

    public enum Registration {
        CREATED,
        UNCHANGED
    }

    public enum IrisWorldStorageState {
        /**
         * Storage resolves and carries a usable frozen pack snapshot.
         */
        PRESENT,
        /**
         * No world directory at all. The server never enumerates the level, so nothing generates; the
         * world generator and Multiverse entries are left alone so putting the folder back restores the world.
         */
        MISSING,
        /**
         * A world directory the server will load that holds no pack snapshot and no world data - the
         * skeleton the server writes back when it saves a level whose folder was deleted underneath it.
         * There is nothing to overwrite, so it is reported and the server starts.
         */
        EMPTY,
        /**
         * A world directory the server will load, whose frozen pack snapshot cannot be used. Iris cannot
         * generate it and nothing else may.
         */
        UNUSABLE,
        /**
         * An Iris world in a vanilla slot whose world generator entry does not name Iris, so the server would build
         * it with the vanilla generator.
         */
        UNBOUND
    }

    public record IrisWorldStorageEntry(
            String configuredWorldName,
            WorldSlotKey worldKey,
            Path storagePath,
            IrisWorldStorageState state,
            String detail
    ) {
        public IrisWorldStorageEntry {
            configuredWorldName = requireName(configuredWorldName, "Configured world name");
            Objects.requireNonNull(worldKey, "worldKey");
            Objects.requireNonNull(storagePath, "storagePath");
            Objects.requireNonNull(state, "state");
        }
    }

    private record IrisWorldCandidate(
            String configuredWorldName,
            NamespacedKey worldKey,
            String configuredGenerator
    ) {
    }

    public record IrisGeneratorBinding(
            String configuredWorldName,
            WorldSlotKey worldKey,
            String dimension
    ) {
        public IrisGeneratorBinding {
            configuredWorldName = requireName(configuredWorldName, "Configured world name");
            WorldSlotKey requiredWorldKey = Objects.requireNonNull(worldKey, "worldKey");
            if (!"iris".equals(requiredWorldKey.namespace())
                    || !requiredWorldKey.key().matches("[a-z0-9_-]+")) {
                throw new IllegalArgumentException("Only safe Iris-managed keys can have LevelStem bindings.");
            }
            dimension = requireName(dimension, "Iris dimension");
        }
    }

    public record WorldGeneratorSnapshot(
            boolean worldsSectionPresent,
            boolean worldSectionPresent,
            boolean generatorPresent,
            String generator,
            boolean seedPresent,
            Long seed
    ) {
        public WorldGeneratorSnapshot {
            if (worldSectionPresent && !worldsSectionPresent) {
                throw new IllegalArgumentException("A world section requires a worlds section.");
            }
            if (!worldSectionPresent && (generatorPresent || seedPresent)) {
                throw new IllegalArgumentException("Generator and seed values require a world section.");
            }
            if (generatorPresent != (generator != null)) {
                throw new IllegalArgumentException("Generator presence and value must agree.");
            }
            if (seedPresent != (seed != null)) {
                throw new IllegalArgumentException("Seed presence and value must agree.");
            }
        }

        private static WorldGeneratorSnapshot absent() {
            return new WorldGeneratorSnapshot(false, false, false, null, false, null);
        }

        private static WorldGeneratorSnapshot absentWorld(boolean worldsSectionPresent) {
            return new WorldGeneratorSnapshot(worldsSectionPresent, false, false, null, false, null);
        }

        private static WorldGeneratorSnapshot configured(String dimension, Long seed) {
            return new WorldGeneratorSnapshot(true, true, true, "Iris:" + dimension, seed != null, seed);
        }

        public boolean matchesGeneratorAndSeed(WorldGeneratorSnapshot other) {
            return generatorPresent == other.generatorPresent
                    && Objects.equals(generator, other.generator)
                    && seedPresent == other.seedPresent
                    && Objects.equals(seed, other.seed);
        }
    }

    public record GeneratorReplacement(
            boolean applied,
            WorldGeneratorSnapshot observed,
            WorldGeneratorSnapshot replacement
    ) {
        public GeneratorReplacement {
            Objects.requireNonNull(observed, "observed");
            Objects.requireNonNull(replacement, "replacement");
        }
    }
}
