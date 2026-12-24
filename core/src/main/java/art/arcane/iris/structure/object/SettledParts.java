package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;

import java.util.Arrays;

/** How far one placement raises or lowers each standing part of its object. */
final class SettledParts {
    static final int LEFT_OUT = Integer.MIN_VALUE;
    /** How far a part may sink below the middle of the ground its feet are on before its lower side hangs instead. */
    private static final int SINK = 2;
    /** Tall parts may sink by this share of their height. */
    private static final int SINK_SHARE = 4;

    private final StandingParts parts;
    private final int[] rises;
    private int lowest;
    private int highest;

    private SettledParts(StandingParts parts, int[] rises) {
        this.parts = parts;
        this.rises = rises;
        for (int rise : rises) {
            if (rise != LEFT_OUT) {
                lowest = Math.min(lowest, rise);
                highest = Math.max(highest, rise);
            }
        }
    }

    /** Null when every part stands on ground as high as the one the object is placed on. */
    static SettledParts of(PlacementContext context, PlacementState state) {
        StandingParts parts = context.self.getStandingParts();
        int anchor = state.placer.getHighest(context.x, context.z, context.self.getLoader(), state.config.isUnderwater());
        int[] rises = new int[parts.stands().size()];
        boolean moved = false;
        for (int part = 0; part < rises.length; part++) {
            int ground = ground(context, state, parts.stands().get(part));
            rises[part] = ground == LEFT_OUT ? LEFT_OUT : ground - anchor;
            moved |= rises[part] != 0;
        }
        return moved ? new SettledParts(parts, rises) : null;
    }

    private static int ground(PlacementContext context, PlacementState state, StandingParts.Stand stand) {
        boolean dry = !state.config.isUnderwater() && !state.config.isOnwater();
        int[] grounds = new int[stand.feet().size()];
        int count = 0;
        for (IrisBlockVector foot : stand.feet()) {
            IrisBlockVector turned = foot.clone();
            state.spin.rotate(turned);
            if (state.translateOffset != null) {
                turned.add(state.translateOffset);
            }
            int x = context.x + (int) Math.round(turned.getX());
            int z = context.z + (int) Math.round(turned.getZ());
            if (dry && state.placer.isUnderwater(x, z)) {
                return LEFT_OUT;
            }
            grounds[count++] = state.placer.getHighest(x, z, context.self.getLoader(), state.config.isUnderwater());
        }
        Arrays.sort(grounds);
        return Math.max(grounds[0], grounds[(count - 1) / 2] - Math.max(SINK, stand.height() / SINK_SHARE));
    }

    /** What to add to the height of a block of the source object, or {@link #LEFT_OUT}. */
    int rise(int source) {
        return rises[parts.partOf(source)];
    }

    int lowest() {
        return lowest;
    }

    int highest() {
        return highest;
    }
}
