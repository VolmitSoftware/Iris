package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackFilter;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackReader;
import art.arcane.iris.generation.datapack.pack.PackStack;
import art.arcane.iris.generation.datapack.upgrade.FormatSteps;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The game and the datapack interpreter over the same packs, to compare them. */
final class LandGame implements AutoCloseable {
    private static final List<String> FOLDERS = List.of("worldgen", "dimension", "dimension_type", "tags/block", "tags/worldgen");
    // Tags of registries that land has nothing to do with name entries that the reader leaves out.
    private static final Pattern OTHER_TAGS = Pattern.compile("data/[^/]+/tags/(?!block/|item/|fluid/|entity_type/|worldgen/).+");
    private static final Pattern LAND = Pattern.compile("data/([^/]+)/(worldgen/[^/]+|dimension)/(.+)\\.json");

    private final HeadlessNativeRegistries game;
    private final DataFiles files;

    private LandGame(HeadlessNativeRegistries game, DataFiles files) {
        this.game = game;
        this.files = files;
    }

    /** One pack of the current format over vanilla, written as text by path. */
    static LandGame of(Map<String, String> pack) throws IOException {
        Map<String, byte[]> bytes = new TreeMap<>();
        pack.forEach((path, text) -> bytes.put(path, text.getBytes(StandardCharsets.UTF_8)));
        HeadlessNativeRegistries game = HeadlessNativeRegistries.load(pack);
        return new LandGame(game, new PackStack(List.of(vanilla(), PackFiles.of("test", PackFormat.CURRENT, bytes))));
    }

    /**
     * Packs as files over vanilla, the lowest first. The game opens them as it does on a server. It does not read packs of
     * an older format, so it gets their files as {@link FormatSteps} upgrades them.
     */
    static LandGame open(List<Path> packs) throws IOException {
        HeadlessNativeBootstrap.initialize();
        Path directory = Files.createTempDirectory("iris-land-");
        List<PackFiles> stack = new ArrayList<>(List.of(vanilla()));
        List<PackResources> resources = new ArrayList<>();
        for (Path path : packs) {
            PackFiles pack = PackReader.read(path);
            stack.add(pack);
            if (pack.format().before(PackFormat.CURRENT)) {
                Path upgraded = upgraded(pack, directory.resolve("pack" + stack.size()));
                resources.addAll(resources(upgraded, new PathPackResources.PathResourcesSupplier(upgraded)));
            } else {
                resources.addAll(resources(path, new FilePackResources.FileResourcesSupplier(path)));
            }
        }
        return new LandGame(HeadlessNativeRegistries.load(directory, resources), new PackStack(stack));
    }

    private static Path upgraded(PackFiles pack, Path directory) throws IOException {
        if (pack.format().before(PackFormat.of(121)) || pack.filter() != PackFilter.NONE) {
            throw new IllegalArgumentException(pack.name() + " cannot be written for the running game");
        }
        for (Map.Entry<String, byte[]> file : pack.files().entrySet()) {
            if (OTHER_TAGS.matcher(file.getKey()).matches()) {
                continue;
            }
            Matcher entry = LAND.matcher(file.getKey());
            byte[] bytes = !entry.matches() ? file.getValue() : FormatSteps.upgrade(pack.format(), entry.group(2),
                    entry.group(1) + ':' + entry.group(3), Json.parse(new String(file.getValue(), StandardCharsets.UTF_8)), note -> {
                        throw new IllegalArgumentException(file.getKey() + ": " + note);
                    }).toString().getBytes(StandardCharsets.UTF_8);
            Path target = directory.resolve(file.getKey()).normalize();
            if (!target.startsWith(directory)) {
                throw new IllegalArgumentException(pack.name() + " has a file outside of itself: " + file.getKey());
            }
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        }
        Files.writeString(directory.resolve("pack.mcmeta"), "{\"pack\": {\"description\": \"\", \"min_format\": %1$d, \"max_format\": %1$d}}"
                .formatted(PackFormat.CURRENT.major()));
        return directory;
    }

    private static List<PackResources> resources(Path path, Pack.ResourcesSupplier supplier) {
        PackLocationInfo location = new PackLocationInfo(path.toString(), Component.literal(path.toString()), PackSource.WORLD, Optional.empty());
        Pack pack = Pack.readMetaAndCreate(location, supplier, PackType.SERVER_DATA,
                new PackSelectionConfig(true, Pack.Position.TOP, false));
        if (pack == null) {
            throw new IllegalArgumentException("The game does not read " + path);
        }
        return pack.open().toList();
    }

    /** What the running game itself brings. */
    static PackFiles vanilla() {
        HeadlessNativeBootstrap.initialize();
        Map<String, byte[]> files = new TreeMap<>();
        try (PackResources vanilla = ServerPacksSource.createVanillaPackSource().fullResources()) {
            for (String folder : FOLDERS) {
                vanilla.listResources(PackType.SERVER_DATA, "minecraft", folder, (id, source) -> {
                    try (InputStream stream = source.get()) {
                        files.put("data/" + id.getNamespace() + '/' + id.getPath(), stream.readAllBytes());
                    } catch (IOException error) {
                        throw new UncheckedIOException(error);
                    }
                });
            }
        }
        return PackFiles.of("vanilla", PackFormat.CURRENT, files);
    }

    DataFiles files() {
        return files;
    }

    RegistryAccess.Frozen registries() {
        return game.registries();
    }

    MultiPackResourceManager resources() {
        return game.resources();
    }

    NoiseGeneratorSettings settings(String id) {
        return game.registries().lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, Identifier.parse(id))).value();
    }

    @Override
    public void close() throws IOException {
        game.close();
    }
}
