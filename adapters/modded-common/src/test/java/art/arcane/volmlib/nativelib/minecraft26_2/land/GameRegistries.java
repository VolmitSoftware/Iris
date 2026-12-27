package art.arcane.volmlib.nativelib.minecraft26_2.land;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** The registries of vanilla as a started server has them, from the data inside the game's jar. */
public record GameRegistries(RegistryAccess.Frozen access) {
    public static GameRegistries load(PackResources... datapacks) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        List<RegistryDataLoader.RegistryData<?>> registries = new NativeLandGame().registries();
        try (MultiPackResourceManager resources = new MultiPackResourceManager(PackType.SERVER_DATA,
                Stream.concat(Stream.of(ServerPacksSource.createVanillaPackSource().fullResources()), Arrays.stream(datapacks)).toList())) {
            RegistryAccess.Frozen builtins = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
            List<Registry.PendingTags<?>> tags = TagLoader.loadTagsForExistingRegistries(resources, builtins);
            List<HolderLookup.RegistryLookup<?>> tagged = TagLoader.buildUpdatedLookups(builtins, tags);
            RegistryAccess.Frozen loaded = RegistryDataLoader.load(resources, tagged, registries, Runnable::run).join();
            tags.forEach(Registry.PendingTags::apply);
            return new GameRegistries(new RegistryAccess.ImmutableRegistryAccess(
                    Stream.concat(builtins.registries(), loaded.registries())).freeze());
        }
    }
}
