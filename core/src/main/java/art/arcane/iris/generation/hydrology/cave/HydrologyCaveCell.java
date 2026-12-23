package art.arcane.iris.generation.hydrology.cave;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.Objects;

public final class HydrologyCaveCell {
    public static final String SEA_FLUID = "@sea";
    private static final byte LIQUID_FLUID = 1;
    private static final byte LIQUID_FORCED_AIR = 3;

    private final HydrologyCaveAction action;
    private final String fluidProfileKey;
    private final NativeBlockState block;
    private final MatterCavern cavern;

    public HydrologyCaveCell(HydrologyCaveAction action, String fluidProfileKey) {
        this(action, fluidProfileKey, null);
    }

    public HydrologyCaveCell(HydrologyCaveAction action, String fluidProfileKey, NativeBlockState block) {
        this.action = Objects.requireNonNull(action);
        if (fluidProfileKey == null || fluidProfileKey.isBlank()) {
            throw new IllegalArgumentException("fluidProfileKey must not be blank");
        }
        if (action.placesBlock() != (block != null)) {
            throw new IllegalArgumentException(action + (block == null ? " needs a block" : " places no block, got " + block.key()));
        }
        this.fluidProfileKey = fluidProfileKey.trim();
        this.block = block;
        this.cavern = action.opens() ? new MatterCavern(true, "", action.fluid() ? LIQUID_FLUID : LIQUID_FORCED_AIR) : null;
    }

    public boolean carves() {
        return action.opens();
    }

    public boolean isWet() {
        return action.fluid();
    }

    public MatterCavern asCavern() {
        return cavern;
    }

    public HydrologyCaveAction action() {
        return action;
    }

    public String fluidProfileKey() {
        return fluidProfileKey;
    }

    /** The block of an action that places one, or null. */
    public NativeBlockState block() {
        return block;
    }

    /** Whether this cell takes the place of one already written there, the same answer for either writing order. */
    public boolean replaces(HydrologyCaveCell existing) {
        if (existing == null) {
            return true;
        }
        if (action.rank() != existing.action.rank()) {
            return action.rank() > existing.action.rank();
        }
        if (action != existing.action) {
            return false;
        }
        int fluid = fluidProfileKey.compareTo(existing.fluidProfileKey);
        return fluid != 0 ? fluid < 0 : block != null && block.key().compareTo(existing.block.key()) < 0;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof HydrologyCaveCell hydrology)) {
            return false;
        }
        return action == hydrology.action && fluidProfileKey.equals(hydrology.fluidProfileKey)
                && (block == null || block.key().equals(hydrology.block.key()));
    }

    @Override
    public int hashCode() {
        int hash = 31 * action.hashCode() + fluidProfileKey.hashCode();
        return block == null ? hash : 31 * hash + block.key().hashCode();
    }

    @Override
    public String toString() {
        return "HydrologyCaveCell[action=" + action + ", fluidProfileKey=" + fluidProfileKey
                + (block == null ? "" : ", block=" + block.key()) + "]";
    }
}
