package art.arcane.iris.generation.block;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Objects;

public final class BlockDataMergeSupport {
    private static volatile StateMerger PLATFORM_MERGER = null;

    private BlockDataMergeSupport() {
    }

    public interface StateMerger {
        NativeBlockState merge(NativeBlockState base, NativeBlockState update);
    }

    public static synchronized StateMerger bindPlatformMerger(StateMerger merger) {
        StateMerger previous = PLATFORM_MERGER;
        PLATFORM_MERGER = Objects.requireNonNull(merger, "merger");
        return previous;
    }

    public static synchronized void restorePlatformMerger(StateMerger merger) {
        PLATFORM_MERGER = merger;
    }

    public static NativeBlockState merge(NativeBlockState base, NativeBlockState update) {
        StateMerger merger = PLATFORM_MERGER;
        if (merger == null) {
            throw new IllegalStateException("No platform state merger is bound; the platform binds one before it places objects");
        }
        return merger.merge(base, update);
    }
}
