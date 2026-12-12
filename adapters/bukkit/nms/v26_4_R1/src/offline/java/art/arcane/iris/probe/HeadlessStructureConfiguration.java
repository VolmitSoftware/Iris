package art.arcane.iris.probe;

import io.papermc.paper.configuration.Configuration;
import io.papermc.paper.configuration.WorldConfiguration;
import io.papermc.paper.configuration.transformation.world.LegacySpigotWorldConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.spongepowered.configurate.BasicConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.ConfigurationNode;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

final class HeadlessStructureConfiguration {
    private static final String WORLD_SETTINGS = "world-settings";
    private static final char PATH_SEPARATOR = '\u0000';
    private static final int RENAMED_WORLDS_VERSION = 12;
    private static final Constructor<WorldConfiguration> CONSTRUCTOR = constructor();
    private static final Method POST_PROCESS = postProcess();

    private HeadlessStructureConfiguration() {
    }

    static WorldConfiguration load(Options options) throws IOException {
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.options().pathSeparator(PATH_SEPARATOR);
            yaml.load(options.source().toFile());
            ConfigurationNode source = BasicConfigurationNode.root().raw(values(yaml));
            ConfigurationNode world = source.hasChild(WORLD_SETTINGS) ? migrateLegacy(source, options) : source;
            return initialize(options, world.node("structure-seeds", "structure-sets"));
        } catch (InvalidConfigurationException | ConfigurateException | ReflectiveOperationException | RuntimeException failure) {
            throw new IOException("Could not initialize native structure configuration from " + options.source(), failure);
        }
    }

    private static ConfigurationNode migrateLegacy(ConfigurationNode source, Options options) throws ConfigurateException {
        int version = source.node(Configuration.LEGACY_CONFIG_VERSION_FIELD).getInt();
        ConfigurationNode settings = source.node(WORLD_SETTINGS);
        ConfigurationNode defaults = settings.node("default").copy();
        defaults.node(Configuration.LEGACY_CONFIG_VERSION_FIELD).raw(version);
        LegacySpigotWorldConfig.migrate(defaults, "spigot.yml world-settings.default", true);
        ConfigurationNode legacy = settings.node(options.legacyWorldName());
        ConfigurationNode selected = version <= RENAMED_WORLDS_VERSION && !legacy.virtual()
                ? legacy : settings.node(options.levelKey().identifier().toString());
        ConfigurationNode world = selected.copy();
        world.node(Configuration.LEGACY_CONFIG_VERSION_FIELD).raw(version);
        LegacySpigotWorldConfig.migrate(world, "spigot.yml world-settings." + selected.key(), false);
        world.mergeFrom(defaults);
        return world;
    }

    private static WorldConfiguration initialize(Options options, ConfigurationNode structureSets)
            throws ReflectiveOperationException {
        WorldConfiguration configuration = CONSTRUCTOR.newInstance(options.levelKey().identifier());
        WorldConfiguration.StructureSeeds seeds = configuration.new StructureSeeds();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : structureSets.childrenMap().entrySet()) {
            ResourceKey<StructureSet> key = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.parse(entry.getKey().toString()));
            Holder<StructureSet> holder = options.structureSets().get(key)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown structure set " + key.identifier()));
            seeds.structureSets.put(holder, seed(key, entry.getValue()));
        }
        POST_PROCESS.invoke(seeds);
        configuration.structureSeeds = seeds;
        return configuration;
    }

    private static Map<String, Object> values(ConfigurationSection section) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            Object value = section.get(key);
            values.put(key, value instanceof ConfigurationSection child ? values(child) : value);
        }
        return values;
    }

    private static long seed(ResourceKey<StructureSet> key, ConfigurationNode node) {
        Object raw = node.raw();
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return ((Number) raw).longValue();
        }
        if (raw instanceof String text) {
            return Long.parseLong(text.trim());
        }
        throw new IllegalArgumentException("Structure seed for " + key.identifier() + " is not a whole number: " + raw);
    }

    private static Constructor<WorldConfiguration> constructor() {
        try {
            Constructor<WorldConfiguration> constructor = WorldConfiguration.class.getDeclaredConstructor(Identifier.class);
            constructor.setAccessible(true);
            return constructor;
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    private static Method postProcess() {
        try {
            Method method = WorldConfiguration.StructureSeeds.class.getDeclaredMethod("postProcess");
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    record Options(Path source, String legacyWorldName, ResourceKey<Level> levelKey, HolderLookup<StructureSet> structureSets) {
        Options {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(legacyWorldName, "legacyWorldName");
            Objects.requireNonNull(levelKey, "levelKey");
            Objects.requireNonNull(structureSets, "structureSets");
        }
    }
}
