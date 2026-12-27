package art.arcane.volmlib.nativelib.minecraft26_2.land;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The registries of vanilla as a server has them, from the data inside the game's jar.
 *
 * @param reading the same with the tags of blocks, which only a started server has bound
 */
public record GameRegistries(RegistryAccess.Frozen access, HolderLookup.Provider reading) {
    public static GameRegistries load(PackResources... datapacks) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        List<RegistryDataLoader.RegistryData<?>> registries = new NativeLandGame().registries();
        try (MultiPackResourceManager resources = new MultiPackResourceManager(PackType.SERVER_DATA,
                Stream.concat(Stream.of(ServerPacksSource.createVanillaPackSource()), Arrays.stream(datapacks)).toList())) {
            RegistryAccess.Frozen builtins = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
            RegistryAccess.Frozen loaded = RegistryDataLoader.load(resources, builtins, registries);
            RegistryAccess.Frozen all = new RegistryAccess.ImmutableRegistryAccess(
                    Stream.concat(builtins.registries(), loaded.registries())).freeze();
            all.registries().forEach(entry -> bindTags(entry.value(), resources));
            return new GameRegistries(all, all);
        }
    }

    // This game reads tags after its registries, not with them.
    private static <T> void bindTags(Registry<T> registry, ResourceManager resources) {
        TagLoader<Holder.Reference<T>> loader = new TagLoader<>(registry::getHolder, Registries.tagsDirPath(registry.key()));
        Map<TagKey<T>, List<Holder<T>>> tags = new HashMap<>();
        loader.loadAndBuild(resources).forEach((id, members) -> tags.put(TagKey.create(registry.key(), id), List.copyOf(members)));
        registry.resetTags();
        registry.bindTags(tags);
    }
}
