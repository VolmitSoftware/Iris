package art.arcane.iris.probe;

import art.arcane.iris.pack.datapack.IrisDatapackCompiler;
import art.arcane.iris.pack.datapack.v264.DataFixerV264;
import art.arcane.volmlib.util.collection.KList;

import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;

import java.io.IOException;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Stream;

final class HeadlessNativeRegistries implements AutoCloseable {
    private final Path directory;
    private final MultiPackResourceManager resources;
    private final RegistryAccess.Frozen registries;

    private HeadlessNativeRegistries(Path directory, MultiPackResourceManager resources, RegistryAccess.Frozen registries) {
        this.directory = directory;
        this.resources = resources;
        this.registries = registries;
    }

    static HeadlessNativeRegistries load(Map<String, String> definitions) throws IOException {
        HeadlessNativeBootstrap.initialize();
        Path directory = Files.createTempDirectory("iris-native-registry-");
        try {
            for (Map.Entry<String, String> definition : definitions.entrySet()) {
                Path file = directory.resolve(definition.getKey()).normalize();
                if (!file.startsWith(directory.resolve("data")) || !file.toString().endsWith(".json")) {
                    throw new IllegalArgumentException("Invalid generated registry resource " + definition.getKey());
                }
                Files.createDirectories(file.getParent());
                Files.writeString(file, definition.getValue());
            }
            return load(directory);
        } catch (IOException | RuntimeException failure) {
            delete(directory);
            throw failure;
        }
    }

    static HeadlessNativeRegistries compile(File pack) throws IOException {
        HeadlessNativeBootstrap.initialize();
        Path directory = Files.createTempDirectory("iris-native-pack-");
        try {
            IrisDatapackCompiler.compile(List.of(pack), new KList<>(directory.toFile()), List.of(),
                    new DataFixerV264(), false,
                    item -> BuiltInRegistries.ITEM.containsKey(Identifier.parse(item)));
            return load(directory);
        } catch (IOException | RuntimeException failure) {
            delete(directory);
            throw failure;
        }
    }

    static HeadlessNativeRegistries load(Path directory) {
        PackLocationInfo location = new PackLocationInfo("iris-headless", Component.literal("Iris"),
                PackSource.WORLD, Optional.empty());
        return load(directory, List.of(new PathPackResources(location, directory)));
    }

    /** Vanilla with {@code packs} on top, the lowest first. Closing it deletes {@code directory}. */
    static HeadlessNativeRegistries load(Path directory, List<PackResources> packs) {
        List<PackResources> stack = new ArrayList<>();
        stack.add(ServerPacksSource.createVanillaPackSource().fullResources());
        stack.addAll(packs);
        MultiPackResourceManager resources = new MultiPackResourceManager(PackType.SERVER_DATA, stack);
        try {
            RegistryAccess.Frozen builtins = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
            List<Registry.PendingTags<?>> tags = TagLoader.loadTagsForExistingRegistries(resources, builtins,
                    ReloadableRegistrarEvent.Cause.INITIAL);
            List<HolderLookup.RegistryLookup<?>> worldContext = TagLoader.buildUpdatedLookups(builtins, tags);
            RegistryAccess.Frozen loaded;
            RegistryAccess.Frozen dimensions;
            try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
                loaded = RegistryDataLoader.load(resources, worldContext,
                        RegistryDataLoader.WORLD_REGISTRIES, executor, ReloadableRegistrarEvent.Cause.INITIAL).join();
                List<HolderLookup.RegistryLookup<?>> dimensionContext =
                        Stream.concat(worldContext.stream(), loaded.listRegistries()).toList();
                dimensions = RegistryDataLoader.load(resources, dimensionContext,
                        RegistryDataLoader.DIMENSION_REGISTRIES, executor, ReloadableRegistrarEvent.Cause.INITIAL).join();
            }
            RegistryAccess.Frozen registries = new RegistryAccess.ImmutableRegistryAccess(Stream.of(
                    builtins.registries(), loaded.registries(), dimensions.registries()).flatMap(Function.identity())).freeze();
            HeadlessNativeBootstrap.bindComponents(registries);
            tags.forEach(Registry.PendingTags::apply);
            return new HeadlessNativeRegistries(directory, resources, registries);
        } catch (RuntimeException failure) {
            resources.close();
            throw failure;
        }
    }

    RegistryAccess.Frozen registries() {
        return registries;
    }

    MultiPackResourceManager resources() {
        return resources;
    }

    @Override
    public void close() throws IOException {
        resources.close();
        delete(directory);
    }

    static void delete(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }
}
