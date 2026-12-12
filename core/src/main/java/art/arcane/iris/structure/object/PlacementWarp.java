package art.arcane.iris.structure.object;

import art.arcane.volmlib.util.noise.CNG;

/**
 * The per-block surface warp of a placement. Every pass that moves a block by the warp goes through here,
 * so the columns the ground filter checks are the columns the blocks are written to.
 */
final class PlacementWarp {
    private final CNG noise;
    private final double half;

    PlacementWarp(CNG noise, double multiplier) {
        this.noise = noise;
        this.half = multiplier / 2D;
    }

    /** Null when the placement's warp is flat. */
    static PlacementWarp of(PlacementContext context, PlacementState state) {
        IrisObjectPlacement config = state.config;
        if (config.getWarp().isFlat()) {
            return null;
        }
        CNG noise = config.getSurfaceWarp(context.rng, context.runtime.scopeFor(context.self.getLoader()));
        return new PlacementWarp(noise, config.getWarp().getMultiplier());
    }

    /**
     * @param column the unwarped block column; the shifted column truncates toward zero like {@code int += double}
     * @param x      the placement origin column added to {@code exactX}
     */
    int x(int column, double exactX, double exactY, double exactZ, int x, int y, int z) {
        column += noise.fitDouble(-half, half, exactX + x, exactY + y, exactZ + z);
        return column;
    }

    int z(int column, double exactX, double exactY, double exactZ, int x, int y, int z) {
        column += noise.fitDouble(-half, half, exactZ + z, exactY + y, exactX + x);
        return column;
    }
}
