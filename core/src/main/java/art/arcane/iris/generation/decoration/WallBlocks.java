package art.arcane.iris.generation.decoration;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Turns palette blocks to the cave wall they hang on. */
final class WallBlocks {
    /** Properties of blocks that only stand on a floor or hang from a ceiling. */
    private static final String[] UPRIGHT_PROPERTIES = {"vertical_direction", "tilt", "flower_amount", "segment_amount", "part", "attachment"};
    /** Blocks whose sides look like they fit a wall, but which break unless something else holds them. */
    private static final Set<String> NOT_HELD_BY_WALLS = Set.of("minecraft:cocoa", "minecraft:fire", "minecraft:piston_head", "minecraft:repeater",
            "minecraft:comparator", "minecraft:big_dripleaf_stem", "minecraft:attached_melon_stem", "minecraft:attached_pumpkin_stem");
    private static final int SIDE_SETS = 1 << WallSide.ALL.length;
    private static final Hanging NEVER = new Hanging(false, new NativeBlockState[SIDE_SETS]);
    private static final Map<NativeBlockState, Hanging> HANGING = new ConcurrentHashMap<>();

    private WallBlocks() {
    }

    /**
     * @param sides the walls that carry this block, as {@link WallSide#bit()} flags
     * @param side  the one of them a block with a single direction hangs on
     * @return null when this block cannot hang on a wall
     */
    static NativeBlockState attach(NativeBlockState state, int sides, WallSide side) {
        Hanging hanging = HANGING.computeIfAbsent(state, WallBlocks::build);
        return hanging.states()[hanging.manySided() ? sides : side.bit()];
    }

    static boolean isSturdy(NativeBlockState state) {
        return IrisSpeleothems.isSturdy(state, true) && IrisSpeleothems.isSturdy(state, false);
    }

    private static Hanging build(NativeBlockState state) {
        if (isUpright(state) || IrisProceduralBlocks.isGravityAffected(state) || NOT_HELD_BY_WALLS.contains(IrisProceduralBlocks.materialKey(state))) {
            return NEVER;
        }
        boolean full = isSturdy(state);
        if (!full && hasSideFaces(state)) {
            return clinging(state);
        }
        NativeBlockState hung = IrisProceduralBlocks.hasProperty(state, "face") ? state.withProperty("face", "wall") : state;
        if (IrisProceduralBlocks.hasProperty(hung, "facing")) {
            return facing(hung);
        }
        if (full || needsNoSupport(state)) {
            return perSide(state, state, state, state);
        }
        if (IrisProceduralBlocks.hasProperty(state, "axis")) {
            NativeBlockState alongZ = state.withProperty("axis", "z");
            NativeBlockState alongX = state.withProperty("axis", "x");
            return perSide(alongZ, alongX, alongZ, alongX);
        }
        return NEVER;
    }

    private static boolean isUpright(NativeBlockState state) {
        for (String property : UPRIGHT_PROPERTIES) {
            if (IrisProceduralBlocks.hasProperty(state, property)) {
                return true;
            }
        }
        String half = IrisProceduralBlocks.propertyValue(state, "half");
        return "upper".equals(half) || "lower".equals(half);
    }

    private static boolean hasSideFaces(NativeBlockState state) {
        for (WallSide side : WallSide.ALL) {
            String face = IrisProceduralBlocks.propertyValue(state, side.direction());
            if (!"true".equals(face) && !"false".equals(face)) {
                return false;
            }
        }
        return true;
    }

    private static Hanging clinging(NativeBlockState state) {
        NativeBlockState clear = state;
        for (String face : IrisProceduralBlocks.FACE_PROPERTIES) {
            if (IrisProceduralBlocks.hasProperty(clear, face)) {
                clear = clear.withProperty(face, "false");
            }
        }
        NativeBlockState[] states = new NativeBlockState[SIDE_SETS];
        for (int sides = 1; sides < SIDE_SETS; sides++) {
            NativeBlockState held = clear;
            for (WallSide side : WallSide.ALL) {
                if ((sides & side.bit()) != 0) {
                    held = held.withProperty(side.direction(), "true");
                }
            }
            states[sides] = held;
        }
        return new Hanging(true, states);
    }

    private static Hanging facing(NativeBlockState state) {
        boolean stairs = IrisProceduralBlocks.hasProperty(state, "shape") && IrisProceduralBlocks.hasProperty(state, "half");
        NativeBlockState[] states = new NativeBlockState[SIDE_SETS];
        for (WallSide side : WallSide.ALL) {
            states[side.bit()] = state.withProperty("facing", (stairs ? side : side.opposite()).direction());
        }
        return new Hanging(false, states);
    }

    /** Leaves and slabs, which are not full blocks but stay where they are put. */
    private static boolean needsNoSupport(NativeBlockState state) {
        String type = IrisProceduralBlocks.propertyValue(state, "type");
        return IrisProceduralBlocks.hasProperty(state, "persistent")
                || "top".equals(type) || "bottom".equals(type) || "double".equals(type);
    }

    private static Hanging perSide(NativeBlockState north, NativeBlockState east, NativeBlockState south, NativeBlockState west) {
        NativeBlockState[] states = new NativeBlockState[SIDE_SETS];
        states[WallSide.NORTH.bit()] = north;
        states[WallSide.EAST.bit()] = east;
        states[WallSide.SOUTH.bit()] = south;
        states[WallSide.WEST.bit()] = west;
        return new Hanging(false, states);
    }

    /** The turned states of one palette block, by the flags of the walls that carry it. */
    private record Hanging(boolean manySided, NativeBlockState[] states) {
    }
}
