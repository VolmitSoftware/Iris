package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.block.BlockDataMergeSupport;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.bukkit.block.data.BlockData;

import java.util.Objects;
import java.util.function.Function;

/**
 * Merges an object's block onto the block already in place through Bukkit block data, reparsing both through the
 * resolver when Bukkit refuses data it did not parse itself.
 */
public final class BukkitStateMerger implements BlockDataMergeSupport.StateMerger {
    private final Function<String, BlockData> resolver;

    public BukkitStateMerger(Function<String, BlockData> resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public NativeBlockState merge(NativeBlockState base, NativeBlockState update) {
        BlockData merged = merge((BlockData) base.nativeHandle(), (BlockData) update.nativeHandle());
        return merged == null ? null : BukkitBlockState.of(merged);
    }

    BlockData merge(BlockData base, BlockData update) {
        try {
            return base.merge(update);
        } catch (IllegalArgumentException e) {
            BlockData normalizedBase = resolve(base);
            BlockData normalizedUpdate = resolve(update);

            if (normalizedBase != null && normalizedUpdate != null) {
                try {
                    return normalizedBase.merge(normalizedUpdate);
                } catch (IllegalArgumentException ignored) {
                    return normalizedUpdate;
                }
            }

            if (normalizedUpdate != null) {
                return normalizedUpdate;
            }

            return update;
        }
    }

    private BlockData resolve(BlockData data) {
        if (data == null) {
            return null;
        }

        String serialized = data.getAsString(false);
        if (serialized == null || serialized.isBlank()) {
            return null;
        }

        return resolver.apply(serialized);
    }
}
