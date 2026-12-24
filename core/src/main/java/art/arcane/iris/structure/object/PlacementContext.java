package art.arcane.iris.structure.object;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.cave.CarveResult;
import art.arcane.iris.structure.object.PlacementContext.TransformedBounds;
import art.arcane.iris.structure.object.PlacementContext.WorldBounds;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import lombok.Getter;

import java.util.Objects;
import java.util.function.BiConsumer;

/** Caller inputs for one placement. Modules keep derived values in PlacementState. */
@Getter
public final class PlacementContext {
    public record TransformedBounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {}
    public record WorldBounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {}

    private static final int AUTOMATIC_Y = -1;

    final IrisObjectPlacement config;
    final IrisData rdata;
    final PackRuntime runtime;
    final IObjectPlacer placer;
    final CarveResult caveResult;
    final RNG rng;
    final IrisObject self;
    final IrisObjectPlacementAlignment alignment;
    final int x;
    final int z;
    final int yv;
    final boolean automatic;
    /** The caller anchored the object under its ground, as with objects hung from an upper dimension. */
    final boolean groundOverhead;
    final BiConsumer<BlockPosition, NativeBlockState> listener;

    public PlacementContext(IrisObjectPlacement config, IrisData rdata, IObjectPlacer placer,
                            CarveResult caveResult, RNG rng, IrisObject self, int x, int z, int yv,
                            BiConsumer<BlockPosition, NativeBlockState> listener) {
        this(config, rdata, placer, caveResult, rng, self, IrisObjectPlacementAlignment.CENTER, x, z, yv, listener);
    }

    public PlacementContext(IrisObjectPlacement config, IrisData rdata, IObjectPlacer placer,
                            CarveResult caveResult, RNG rng, IrisObject self, IrisObjectPlacementAlignment alignment,
                            int x, int z, int yv, BiConsumer<BlockPosition, NativeBlockState> listener) {
        this(config, rdata, placer, caveResult, rng, self, alignment, x, z, yv, false, false, listener);
    }

    private PlacementContext(IrisObjectPlacement config, IrisData rdata, IObjectPlacer placer,
                             CarveResult caveResult, RNG rng, IrisObject self, IrisObjectPlacementAlignment alignment,
                             int x, int z, int yv, boolean automatic, boolean groundOverhead,
                             BiConsumer<BlockPosition, NativeBlockState> listener) {
        this.placer = Objects.requireNonNull(placer, "Object placer is required.");
        this.config = Objects.requireNonNull(config, "Object placement config is required.");
        this.rng = Objects.requireNonNull(rng, "Object placement RNG is required.");
        this.rdata = Objects.requireNonNull(rdata, "Object placement data is required.");
        this.runtime = PackRuntime.of(placer.getEngine(), rdata);
        this.self = Objects.requireNonNull(self, "Object is required.");
        this.alignment = Objects.requireNonNull(alignment, "Object placement alignment is required.");
        this.caveResult = caveResult;
        this.x = x;
        this.z = z;
        this.yv = yv;
        this.automatic = automatic;
        this.groundOverhead = groundOverhead;
        this.listener = listener;
    }

    public static PlacementContext automatic(IrisObjectPlacement config, IrisData rdata, IObjectPlacer placer,
                                             CarveResult caveResult, RNG rng, IrisObject self, IrisObjectPlacementAlignment alignment,
                                             int x, int z, BiConsumer<BlockPosition, NativeBlockState> listener) {
        return new PlacementContext(config, rdata, placer, caveResult, rng, self, alignment, x, z, AUTOMATIC_Y, true, false, listener);
    }

    public static PlacementContext overhead(IrisObjectPlacement config, IrisData rdata, IObjectPlacer placer,
                                            RNG rng, IrisObject self, int x, int z, int yv,
                                            BiConsumer<BlockPosition, NativeBlockState> listener) {
        return new PlacementContext(config, rdata, placer, null, rng, self, IrisObjectPlacementAlignment.CENTER,
                x, z, yv, false, true, listener);
    }

    /** Reports a block that was written beside the object's own, so that it belongs to the placement like they do. */
    void report(int blockX, int blockY, int blockZ, NativeBlockState state) {
        if (listener != null) {
            listener.accept(new BlockPosition(blockX, blockY, blockZ), state);
        }
    }
}
