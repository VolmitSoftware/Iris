package art.arcane.iris.pack.datapack;

import art.arcane.iris.platform.bukkit.nms.INMSBinding;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** Answers registry questions through the server's native binding, resolved on every call. */
final class BukkitWorldgenRegistry implements ServerWorldgenRegistry {
    private final Supplier<INMSBinding> binding;

    BukkitWorldgenRegistry(Supplier<INMSBinding> binding) {
        this.binding = Objects.requireNonNull(binding, "binding");
    }

    @Override
    public boolean supportsDataPacks() {
        return binding.get().supportsDataPacks();
    }

    @Override
    public boolean supportsIrisWorldGeneration() {
        return binding.get().supportsIrisWorldGeneration();
    }

    @Override
    public boolean hasBiome(String key) {
        return binding.get().hasBiome(key);
    }

    @Override
    public boolean missingDimensionTypes(String... keys) {
        return binding.get().missingDimensionTypes(keys);
    }

    @Override
    public List<String> structureKeys() {
        return binding.get().getStructureKeys();
    }
}
