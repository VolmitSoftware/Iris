package art.arcane.iris.structure.object;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockResolver;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Set;

/** How a block takes part when an object in a cave is seated on the rock. */
public enum StudioSeatBlocks {
    /** Fills the gap down to the ground, also under its neighbours. */
    ROCK,
    /** Finds the ground for an object without rock at its foot. */
    TRUNK,
    /** Finds the ground, and stands on the rock of its neighbours. */
    OTHER;

    /** Null for a block that Iris leaves out of the search. */
    public static StudioSeatBlocks of(NativeBlockState state) {
        if (!IrisObjectShaping.shouldStilt(state, Set.of())) {
            return null;
        }
        NativeBlockState under = under(state);
        return IrisObjectShaping.isStiltFiller(under) ? ROCK : IrisObjectShaping.isTrunk(under) ? TRUNK : OTHER;
    }

    /** The block that goes under this one. */
    public static NativeBlockState under(NativeBlockState state) {
        return PlacementPalette.standsOnDirt(state) ? NativeBlockResolver.strictParse("minecraft:dirt") : state;
    }
}
