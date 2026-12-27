package art.arcane.iris.structure.object;

import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.structure.object.PlacementContext.TransformedBounds;
import art.arcane.iris.structure.object.PlacementContext.WorldBounds;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.math.Position2;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.Objects;

/** Results and accumulators owned by one placement, never by a shared module or plan. */
@Getter
@Setter
public final class PlacementState {
    IrisObjectPlacement config;
    IObjectPlacer placer;
    /** The placement's rotation, or the quarter turn next to it for an object that makes no other. */
    IrisObjectRotation rotation;
    SpinKernel spin;
    int spinX;
    int spinY;
    int spinZ;
    boolean ceilingHang;
    boolean caveUnseated;
    IrisBlockVector translateOffset;
    int rty;
    int ty;
    int yrand;
    int warpMargin;
    int y;
    TransformedBounds bounds;
    WorldBounds worldBounds;
    /** Null when the whole object is at one height. */
    SettledParts settled;
    /** Whether each part was measured against the water and the sea floor. */
    boolean sunken;
    IrisPaintSurfaceProjection paintProjection;
    art.arcane.volmlib.util.collection.KList<IrisBlockVector> paintSupport;
    TreeGrounding.Plan grounding;
    ObjectPlacementBake bake;
    PlacementPalette palette;
    int vacuumLowest = Integer.MAX_VALUE;
    int vacuumHighest = Integer.MIN_VALUE;
    KMap<Position2, Integer> snowHeights;
    // Columns the ground filter footprint already checked, so the warped pass skips them.
    LongOpenHashSet groundColumns;

    @Setter(AccessLevel.NONE)
    private String rejection;

    PlacementState(PlacementContext context) {
        this(-1, null);
        config = context.config;
        placer = context.placer;
    }

    PlacementState(int y, TransformedBounds bounds) {
        this.y = y;
        this.bounds = bounds;
    }

    /** The first rejection is terminal. Each guard decides whether forcePlace exempts its rule. */
    public void reject(String reason) {
        Objects.requireNonNull(reason, "Rejection reason");
        if (rejection == null) {
            rejection = reason;
        }
    }

    public boolean isRejected() {
        return rejection != null;
    }

    public int heightOrRejected() {
        return isRejected() ? -1 : y;
    }
}
