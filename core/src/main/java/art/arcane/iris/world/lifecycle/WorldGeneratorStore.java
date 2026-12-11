package art.arcane.iris.world.lifecycle;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The server file that tells CraftServer which plugin generates each world it loads at startup.
 * <p>
 * Spigot, and Paper-family servers through 26.3, read {@code worlds.<name>.generator} from {@code bukkit.yml}.
 * Paper 26.4 removed {@code bukkit.yml}: CraftServer reads {@code world-generators.<name>.generator} from the
 * in-memory {@code GlobalConfiguration}, loaded from {@code paper-global.yml} at startup and on
 * {@code /paper reload}, and it migrates an existing {@code bukkit.yml} into that file on the first start.
 */
public abstract sealed class WorldGeneratorStore permits WorldGeneratorStore.BukkitYml, WorldGeneratorStore.PaperGlobal {
    private static final String DEFAULT_WORLD_CONTAINER = ".";

    private final Path file;

    private WorldGeneratorStore(Path file) {
        this.file = Objects.requireNonNull(file, "file").toAbsolutePath().normalize();
    }

    public static WorldGeneratorStore bukkitYml(Path file) {
        return new BukkitYml(file);
    }

    /**
     * @param legacyBukkitYml the {@code bukkit.yml} Paper still migrates when it is present, read and kept in
     *                        step until Paper has moved it into {@code legacy-backup}
     */
    public static WorldGeneratorStore paperGlobal(Path paperGlobal, Path legacyBukkitYml) {
        return new PaperGlobal(paperGlobal, legacyBukkitYml);
    }

    public Path file() {
        return file;
    }

    public String fileName() {
        Path name = file.getFileName();
        return name == null ? file.toString() : name.toString();
    }

    public String generatorKey(String worldName) {
        return format().generatorKey(worldName);
    }

    public abstract Format format();

    String sectionKey() {
        return format().sectionKey;
    }

    /**
     * Whether a {@code seed} written next to the generator survives. Paper's world-generator record has no seed,
     * and Paper drops what it does not map when it rewrites the file.
     */
    abstract boolean persistsSeed();

    abstract Document load() throws IOException;

    abstract boolean present();

    Document loadIfPresent() throws IOException {
        return present() ? load() : Document.absent(this);
    }

    abstract String readWorldContainer() throws IOException;

    @Override
    public String toString() {
        return file.toString();
    }

    public enum Format {
        BUKKIT_YML("bukkit.yml", "worlds"),
        PAPER_GLOBAL("paper-global.yml", "world-generators");

        private static final String SPIGOT_API = "org.bukkit.Server$Spigot";

        private final String defaultFileName;
        private final String sectionKey;

        Format(String defaultFileName, String sectionKey) {
            this.defaultFileName = defaultFileName;
            this.sectionKey = sectionKey;
        }

        public String defaultFileName() {
            return defaultFileName;
        }

        public String generatorKey(String worldName) {
            return sectionKey + "." + worldName + ".generator";
        }

        public static Format detect() {
            return detect(Bukkit.class.getClassLoader());
        }

        /**
         * Paper 26.4 moved world generators from bukkit.yml to paper-global.yml in the same change that dropped
         * {@code Server.Spigot#getConfig}. Spigot and older Paper still expose it and still read bukkit.yml.
         */
        public static Format detect(ClassLoader serverClassLoader) {
            if (serverClassLoader == null) {
                return BUKKIT_YML;
            }
            try {
                serverClassLoader.loadClass(SPIGOT_API).getMethod("getConfig");
                return BUKKIT_YML;
            } catch (NoSuchMethodException removed) {
                return PAPER_GLOBAL;
            } catch (ClassNotFoundException | LinkageError absent) {
                return BUKKIT_YML;
            }
        }
    }

    static final class BukkitYml extends WorldGeneratorStore {
        private BukkitYml(Path file) {
            super(file);
        }

        @Override
        public Format format() {
            return Format.BUKKIT_YML;
        }

        @Override
        boolean persistsSeed() {
            return true;
        }

        @Override
        boolean present() {
            return Files.exists(file(), LinkOption.NOFOLLOW_LINKS);
        }

        @Override
        Document load() throws IOException {
            YamlConfiguration configuration = loadYaml(this);
            Object raw = configuration.get(sectionKey());
            Object section = raw instanceof ConfigurationSection worlds ? toMap(worlds) : raw;
            return new Document(this, section, (Map<String, Object> original,
                                                Map<String, Object> updated,
                                                boolean requireAtomicReplacement) -> {
                sync(configuration, sectionKey(), original, updated);
                writeAtomic(this, configuration.saveToString(), requireAtomicReplacement);
            });
        }

        @Override
        String readWorldContainer() throws IOException {
            if (!present()) {
                return DEFAULT_WORLD_CONTAINER;
            }
            if (!Files.isRegularFile(file())) {
                throw new IOException("Configured Bukkit configuration is not a regular file: " + file());
            }
            Object configured = loadYaml(this).get("settings.world-container");
            if (configured == null) {
                return DEFAULT_WORLD_CONTAINER;
            }
            return requireWorldContainer(configured, "Bukkit settings.world-container");
        }
    }

    static final class PaperGlobal extends WorldGeneratorStore {
        private static final String SECTION = "world-generators";
        private static final List<String> MIGRATED_KEYS = List.of("generator", "biome-provider");
        private static final Pattern SECTION_LINE = Pattern.compile(
                "^(world-generators|\"world-generators\"|'world-generators')\\s*:(\\s.*)?$");

        private final BukkitYml legacy;

        private PaperGlobal(Path file, Path legacyBukkitYml) {
            super(file);
            this.legacy = legacyBukkitYml == null ? null : new BukkitYml(legacyBukkitYml);
        }

        @Override
        public Format format() {
            return Format.PAPER_GLOBAL;
        }

        @Override
        boolean persistsSeed() {
            return false;
        }

        @Override
        boolean present() {
            return Files.exists(file(), LinkOption.NOFOLLOW_LINKS) || legacyPending();
        }

        /**
         * Paper converts bukkit.yml whenever it exists as a regular file, merging its world generators into
         * paper-global.yml without overwriting entries already there, then moves it into legacy-backup.
         * Plugin bootstrap runs before that conversion, so on the first 26.4 start both files are live.
         */
        private boolean legacyPending() {
            return legacy != null && Files.isRegularFile(legacy.file());
        }

        @Override
        Document load() throws IOException {
            boolean paperPresent = Files.exists(file(), LinkOption.NOFOLLOW_LINKS);
            Document legacyDocument = legacyPending() ? legacy.load() : null;
            if (!paperPresent && legacyDocument == null) {
                requireRegularFile(this);
            }
            PaperGlobalText paper = paperPresent ? PaperGlobalText.read(this) : null;
            Object paperSection = paper == null ? null : paper.root().get(SECTION);
            Object section = merge(paperSection, legacyDocument == null ? null : legacyDocument.section());
            return new Document(this, section, (Map<String, Object> original,
                                                Map<String, Object> updated,
                                                boolean requireAtomicReplacement) -> {
                if (paper != null) {
                    String text = paper.withSection(SECTION_LINE, render(updated));
                    if (!text.equals(paper.text())) {
                        writeAtomic(this, text, requireAtomicReplacement);
                    }
                }
                if (legacyDocument != null && mirror(legacyDocument, updated, paper == null)) {
                    legacyDocument.save(requireAtomicReplacement);
                }
            });
        }

        @Override
        String readWorldContainer() throws IOException {
            if (legacyPending()) {
                Object legacyContainer = loadYaml(legacy).get("settings.world-container");
                if (legacyContainer != null) {
                    return requireWorldContainer(legacyContainer, "Bukkit settings.world-container");
                }
            }
            if (!Files.exists(file(), LinkOption.NOFOLLOW_LINKS)) {
                return DEFAULT_WORLD_CONTAINER;
            }
            if (!Files.isRegularFile(file())) {
                throw new IOException("Configured Paper global configuration is not a regular file: " + file());
            }
            Object misc = PaperGlobalText.read(this).root().get("misc");
            Object configured = misc instanceof Map<?, ?> miscSection ? miscSection.get("world-container") : null;
            if (configured == null) {
                return DEFAULT_WORLD_CONTAINER;
            }
            return requireWorldContainer(configured, "Paper misc.world-container");
        }

        private static Object merge(Object paperSection, Object legacySection) {
            if (!(legacySection instanceof Map<?, ?> legacyWorlds)) {
                return paperSection;
            }
            if (paperSection != null && !(paperSection instanceof Map<?, ?>)) {
                return paperSection;
            }
            Map<String, Object> merged = paperSection == null
                    ? new LinkedHashMap<>()
                    : copy(castMap(paperSection));
            for (Map.Entry<?, ?> entry : legacyWorlds.entrySet()) {
                if (!(entry.getValue() instanceof Map<?, ?> legacyWorld)) {
                    continue;
                }
                Map<String, Object> migrated = new LinkedHashMap<>();
                for (String key : MIGRATED_KEYS) {
                    if (legacyWorld.get(key) != null) {
                        migrated.put(key, legacyWorld.get(key));
                    }
                }
                if (migrated.isEmpty()) {
                    continue;
                }
                String name = String.valueOf(entry.getKey());
                Object existing = merged.get(name);
                if (existing == null) {
                    merged.put(name, migrated);
                } else if (existing instanceof Map<?, ?> existingWorld) {
                    Map<String, Object> combined = copy(castMap(existingWorld));
                    migrated.forEach(combined::putIfAbsent);
                    merged.put(name, combined);
                }
            }
            return merged;
        }

        /**
         * Brings the unconverted bukkit.yml in line with the merged view, so Paper's migration later in the same
         * start does not bring back an entry that was removed or changed. New entries only go there when there is
         * no paper-global.yml yet to receive them.
         */
        private static boolean mirror(Document legacyDocument, Map<String, Object> updated, boolean addMissing)
                throws IOException {
            Map<String, Object> target = updated == null ? Map.of() : updated;
            Map<String, Object> worlds = legacyDocument.worlds();
            Set<String> names = new LinkedHashSet<>();
            if (worlds != null) {
                names.addAll(worlds.keySet());
            }
            if (addMissing) {
                names.addAll(target.keySet());
            }
            boolean changed = false;
            for (String name : names) {
                Object desired = target.get(name);
                Map<String, Object> desiredWorld = desired instanceof Map<?, ?> desiredMap ? castMap(desiredMap) : Map.of();
                Object current = worlds == null ? null : worlds.get(name);
                if (current != null && !(current instanceof Map<?, ?>)) {
                    continue;
                }
                Map<String, Object> world = current == null ? new LinkedHashMap<>() : castMap(current);
                for (String key : MIGRATED_KEYS) {
                    Object value = desiredWorld.get(key);
                    if (Objects.equals(world.get(key), value)) {
                        continue;
                    }
                    if (value == null) {
                        world.remove(key);
                    } else {
                        world.put(key, value);
                    }
                    changed = true;
                }
                if (current == null && !world.isEmpty()) {
                    worlds = legacyDocument.requireWorlds();
                    worlds.put(name, world);
                } else if (current != null && world.isEmpty()) {
                    worlds.remove(name);
                }
            }
            legacyDocument.dropEmptyWorlds();
            return changed;
        }

        private static String render(Map<String, Object> worlds) {
            if (worlds == null || worlds.isEmpty()) {
                return SECTION + ": {}";
            }
            DumperOptions options = new DumperOptions();
            options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            options.setIndent(2);
            options.setSplitLines(false);
            Map<String, Object> root = new LinkedHashMap<>();
            root.put(SECTION, worlds);
            return new Yaml(options).dump(root).stripTrailing();
        }
    }

    /**
     * paper-global.yml as text. Paper writes it through Configurate with its own comments, ordering and key names
     * that Bukkit's YamlConfiguration would split on dots, so only the {@code world-generators} block is rewritten
     * and every other line is kept byte for byte.
     */
    private record PaperGlobalText(String text, Map<String, Object> root) {
        static PaperGlobalText read(PaperGlobal store) throws IOException {
            requireRegularFile(store);
            String text = Files.readString(store.file(), StandardCharsets.UTF_8);
            Object parsed;
            try {
                parsed = new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
            } catch (YAMLException exception) {
                throw new IOException(store.fileName() + " is invalid and was not changed.", exception);
            }
            if (parsed != null && !(parsed instanceof Map<?, ?>)) {
                throw new IOException(store.fileName() + " is invalid and was not changed.");
            }
            Map<String, Object> root = parsed == null ? Map.of() : castMap(parsed);
            return new PaperGlobalText(text, root);
        }

        String withSection(Pattern sectionLine, String block) {
            String separator = text.contains("\r\n") ? "\r\n" : "\n";
            List<String> lines = new ArrayList<>(List.of(text.split("\r?\n", -1)));
            List<String> replacement = List.of(block.split("\n", -1));
            int start = -1;
            for (int index = 0; index < lines.size(); index++) {
                if (sectionLine.matcher(lines.get(index)).matches()) {
                    start = index;
                    break;
                }
            }
            if (start < 0) {
                boolean endsWithNewline = text.isEmpty() || text.endsWith("\n");
                return text + (endsWithNewline ? "" : separator) + String.join(separator, replacement) + separator;
            }
            int end = start;
            for (int index = start + 1; index < lines.size(); index++) {
                String line = lines.get(index);
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith(" ") || line.startsWith("\t")) {
                    end = index;
                    continue;
                }
                break;
            }
            lines.subList(start, end + 1).clear();
            lines.addAll(start, replacement);
            return String.join(separator, lines);
        }
    }

    @FunctionalInterface
    interface Writer {
        void write(Map<String, Object> original, Map<String, Object> updated, boolean requireAtomicReplacement)
                throws IOException;
    }

    /**
     * The generator section of one store, loaded as plain maps. Mutate {@link #worlds()} and {@link #save}
     * hands the store both the loaded and the changed view, so it rewrites only what changed.
     */
    static final class Document {
        private final WorldGeneratorStore store;
        private final Object section;
        private final Map<String, Object> original;
        private final Writer writer;
        private Map<String, Object> worlds;

        private Document(WorldGeneratorStore store, Object section, Writer writer) {
            this.store = store;
            this.section = section;
            this.writer = writer;
            this.original = section instanceof Map<?, ?> map ? copy(castMap(map)) : null;
            this.worlds = section instanceof Map<?, ?> map ? copy(castMap(map)) : null;
        }

        private static Document absent(WorldGeneratorStore store) {
            return new Document(store, null, (Map<String, Object> original,
                                              Map<String, Object> updated,
                                              boolean requireAtomicReplacement) -> requireRegularFile(store));
        }

        WorldGeneratorStore store() {
            return store;
        }

        Object section() {
            return section;
        }

        boolean malformed() {
            return section != null && !(section instanceof Map<?, ?>);
        }

        Map<String, Object> worlds() {
            return worlds;
        }

        Map<String, Object> requireWorlds() throws IOException {
            if (malformed()) {
                throw new IOException(store.fileName() + " " + store.sectionKey()
                        + " entry is not a section and was not changed.");
            }
            if (worlds == null) {
                worlds = new LinkedHashMap<>();
            }
            return worlds;
        }

        void dropEmptyWorlds() {
            if (worlds != null && worlds.isEmpty()) {
                worlds = null;
            }
        }

        void save(boolean requireAtomicReplacement) throws IOException {
            writer.write(original, worlds, requireAtomicReplacement);
        }
    }

    private static String requireWorldContainer(Object configured, String label) throws IOException {
        if (!(configured instanceof String value)) {
            throw new IOException(label + " must be a path string");
        }
        if (value.isBlank()) {
            throw new IOException("Configured world container is empty");
        }
        return value;
    }

    private static YamlConfiguration loadYaml(WorldGeneratorStore store) throws IOException {
        requireRegularFile(store);
        YamlConfiguration configuration = new YamlConfiguration();
        try {
            configuration.load(store.file().toFile());
            return configuration;
        } catch (InvalidConfigurationException exception) {
            throw new IOException(store.fileName() + " is invalid and was not changed.", exception);
        }
    }

    private static void sync(
            YamlConfiguration configuration,
            String sectionKey,
            Map<String, Object> original,
            Map<String, Object> updated
    ) {
        if (updated == null) {
            configuration.set(sectionKey, null);
            return;
        }
        ConfigurationSection worlds = configuration.getConfigurationSection(sectionKey);
        if (worlds == null) {
            worlds = configuration.createSection(sectionKey);
        }
        Map<String, Object> before = original == null ? Map.of() : original;
        for (String name : before.keySet()) {
            if (!updated.containsKey(name)) {
                worlds.set(name, null);
            }
        }
        for (Map.Entry<String, Object> entry : updated.entrySet()) {
            Object previous = before.get(entry.getKey());
            if (Objects.equals(previous, entry.getValue())) {
                continue;
            }
            if (!(entry.getValue() instanceof Map<?, ?> world)) {
                worlds.set(entry.getKey(), entry.getValue());
                continue;
            }
            ConfigurationSection section = worlds.getConfigurationSection(entry.getKey());
            if (section == null) {
                section = worlds.createSection(entry.getKey());
            }
            Map<String, Object> previousWorld = previous instanceof Map<?, ?> map ? castMap(map) : Map.of();
            Map<String, Object> updatedWorld = castMap(world);
            for (String key : previousWorld.keySet()) {
                if (!updatedWorld.containsKey(key)) {
                    section.set(key, null);
                }
            }
            for (Map.Entry<String, Object> value : updatedWorld.entrySet()) {
                if (!Objects.equals(previousWorld.get(value.getKey()), value.getValue())) {
                    section.set(value.getKey(), value.getValue());
                }
            }
        }
    }

    private static void writeAtomic(WorldGeneratorStore store, String content, boolean requireAtomicReplacement)
            throws IOException {
        Path target = store.file();
        requireRegularFile(store);
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException(store.fileName() + " target has no parent: " + target);
        }
        Files.createDirectories(parent);
        Path staged = Files.createTempFile(parent, ".iris-world-generators-", ".yml");
        try {
            Files.writeString(staged, content, StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            requireRegularFile(store);
            try {
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                if (requireAtomicReplacement) {
                    throw new IOException("Exact world replacement requires atomic " + store.fileName()
                            + " publication on this filesystem.", exception);
                }
                Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
            }
            // The generator file is the commit record the bootstrap reconciles against; its rename
            // needs the same directory-durability barrier the journal and world moves get.
            if (requireAtomicReplacement) {
                DirectoryDurability.forceDirectoryRequired(parent);
            } else {
                DirectoryDurability.forceDirectoryAfterCommit(parent,
                        "A " + store.fileName() + " world generator change");
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    static void requireRegularFile(WorldGeneratorStore store) throws IOException {
        Path path = store.file();
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            throw new IOException(store.fileName() + " does not exist and was not changed: " + path, missing);
        }
        if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
            throw new IOException(store.fileName() + " must be an existing regular file and was not changed: " + path);
        }
    }

    private static Map<String, Object> toMap(ConfigurationSection section) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            Object value = section.get(key);
            result.put(key, value instanceof ConfigurationSection child ? toMap(child) : value);
        }
        return result;
    }

    private static Map<String, Object> copy(Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            result.put(entry.getKey(), entry.getValue() instanceof Map<?, ?> child ? copy(castMap(child)) : entry.getValue());
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object map) {
        Map<?, ?> source = (Map<?, ?>) map;
        for (Object key : source.keySet()) {
            if (!(key instanceof String)) {
                Map<String, Object> converted = new LinkedHashMap<>();
                source.forEach((Object name, Object value) -> converted.put(String.valueOf(name), value));
                return converted;
            }
        }
        return (Map<String, Object>) source;
    }
}
