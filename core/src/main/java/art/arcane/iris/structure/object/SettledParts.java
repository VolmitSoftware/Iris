package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;

import java.util.Arrays;

/** How far one placement raises or lowers each standing part of its object, and which parts do not fit where they would stand. */
final class SettledParts {
    static final int LEFT_OUT = Integer.MIN_VALUE;
    /** How far a part may sink below the middle of the ground its feet are on before its lower side hangs instead. */
    private static final int SINK = 2;
    /** Tall parts may sink by this share of their height. */
    private static final int SINK_SHARE = 4;
    /** What is placed under water keeps this share of its height as water above it, at least one and at most three blocks. */
    private static final int COVER_SHARE = 8;
    private static final int MAX_COVER = 3;
    /** The same as {@link #SINK} on the sea floor, for parts of any height. */
    private static final int SUNKEN_SINK = 1;
    /** At most one block in so many of what rises out of level ground may be buried in a slope of the sea floor. */
    private static final int BURIED_SHARE = 4;
    /** How far a column may hang above the sea floor, and at most one in so many may hang higher. */
    private static final int HANG = 1;
    private static final int HANGING_SHARE = 6;

    private final StandingParts parts;
    private final int[] rises;
    private int lowest;
    private int highest;
    private final boolean mostlyLeftOut;

    private SettledParts(StandingParts parts, int[] rises) {
        this.parts = parts;
        this.rises = rises;
        int blocks = 0;
        int leftOut = 0;
        for (int part = 0; part < rises.length; part++) {
            blocks += parts.stands().get(part).blocks();
            if (rises[part] == LEFT_OUT) {
                leftOut += parts.stands().get(part).blocks();
            } else {
                lowest = Math.min(lowest, rises[part]);
                highest = Math.max(highest, rises[part]);
            }
        }
        this.mostlyLeftOut = leftOut * 2 > blocks;
    }

    /** Null when every part stands on ground as high as the one the object is placed on. */
    static SettledParts of(PlacementContext context, PlacementState state) {
        StandingParts parts = context.self.getStandingParts();
        int anchor = state.placer.getHighest(context.x, context.z, context.self.getLoader(), state.config.isUnderwater());
        int[] rises = new int[parts.stands().size()];
        boolean sunken = state.config.isUnderwater() && !state.config.isForcePlace();
        boolean moved = false;
        for (int part = 0; part < rises.length; part++) {
            StandingParts.Stand stand = parts.stands().get(part);
            int ground = ground(context, state, stand, sunken);
            rises[part] = ground == LEFT_OUT ? LEFT_OUT : ground - anchor;
            if (sunken && !liesOnSeaFloor(context, state, stand, rises[part])) {
                rises[part] = LEFT_OUT;
            }
            moved |= rises[part] != 0;
        }
        return moved ? new SettledParts(parts, rises) : null;
    }

    private static int ground(PlacementContext context, PlacementState state, StandingParts.Stand stand, boolean sunken) {
        boolean dry = !state.config.isUnderwater() && !state.config.isOnwater();
        int[] grounds = new int[stand.feet().size()];
        int count = 0;
        for (IrisBlockVector foot : stand.feet()) {
            IrisBlockVector turned = turned(state, foot);
            int x = context.x + (int) Math.round(turned.getX());
            int z = context.z + (int) Math.round(turned.getZ());
            if (dry && state.placer.isUnderwater(x, z)) {
                return LEFT_OUT;
            }
            grounds[count++] = state.placer.getHighest(x, z, context.self.getLoader(), state.config.isUnderwater());
        }
        Arrays.sort(grounds);
        int sink = sunken ? SUNKEN_SINK : Math.max(SINK, stand.height() / SINK_SHARE);
        return Math.max(grounds[0], grounds[(count - 1) / 2] - sink);
    }

    /** Whether water covers the part and the sea floor neither buries it nor falls away under it. */
    private static boolean liesOnSeaFloor(PlacementContext context, PlacementState state, StandingParts.Stand stand, int rise) {
        IrisBlockVector foot = turned(state, stand.feet().getFirst());
        int surface = state.placer.getFluidHeight(context.x + (int) Math.round(foot.getX()), context.z + (int) Math.round(foot.getZ()));
        if (state.y + stand.top() + rise + Math.clamp(stand.height() / COVER_SHARE, 1, MAX_COVER) > surface) {
            return false;
        }
        int layer = -context.self.getCenter().getBlockY();
        int level = state.y + layer + rise;
        int height = 0;
        int buried = 0;
        int hanging = 0;
        for (StandingParts.Column column : stand.columns()) {
            IrisBlockVector turned = turned(state, new IrisBlockVector(column.x(), 0, column.z()));
            int ground = state.placer.getHighest(context.x + (int) Math.round(turned.getX()), context.z + (int) Math.round(turned.getZ()),
                    context.self.getLoader(), true);
            height += column.top() - layer;
            buried += Math.clamp(ground - level, 0, column.top() - layer);
            if (ground + HANG < state.y + column.bottom() + rise - 1) {
                hanging++;
            }
        }
        return buried * BURIED_SHARE <= height && hanging * HANGING_SHARE <= stand.columns().size();
    }

    private static IrisBlockVector turned(PlacementState state, IrisBlockVector position) {
        IrisBlockVector turned = position.clone();
        state.spin.rotate(turned);
        if (state.translateOffset != null) {
            turned.add(state.translateOffset);
        }
        return turned;
    }

    /** What to add to the height of a block of the source object, or {@link #LEFT_OUT}. */
    int rise(int source) {
        return rises[parts.partOf(source)];
    }

    boolean mostlyLeftOut() {
        return mostlyLeftOut;
    }

    int lowest() {
        return lowest;
    }

    int highest() {
        return highest;
    }
}
