package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;

import java.util.ArrayList;
import java.util.List;

/**
 * How the water of a sinking river drops along its way: rapids through the mouth, then level runs with waterfalls between them, and a
 * hall at the end.
 *
 * @param steps  the drops in the order the water meets them
 * @param length blocks from the start to the end of the hall
 * @param hall   blocks from the start to where the hall opens
 */
record Descent(int top, List<Step> steps, float length, float hall) {
    /** Blocks from the start by which rock has to cover the passage. */
    static final float COVERED = 60f;
    private static final float RAPID = 8f;
    /** The game turns water that falls a single block into still water at inner corners, which would raise the run below. */
    private static final int LEAST_STEP = 2;
    private static final int RAPIDS = 12;
    private static final float MIN_RUN = 13f;
    private static final float ROOMY_RUN = 18f;
    private static final float HALL_SPAN = 2.3f;
    private static final long SALT = 0x44455343454e54L;

    /** @param height blocks the water drops there, at least {@link #LEAST_STEP} */
    record Step(float at, int height) {
    }

    /**
     * A descent from {@code top} that stays at or above {@code lowest}, or null where there is not enough room for the least drop.
     *
     * @param river blocks from the start that still belong to the river, which keeps its level there
     */
    static Descent of(long id, HydrologySettings.SinkingRivers config, int top, int lowest, float river) {
        float share = unit(id, 0);
        float hallSpan = HALL_SPAN * (config.hallRadius().min() + unit(id, 1) * (config.hallRadius().max() - config.hallRadius().min()));
        int wanted = Math.round(config.drop().min() + Math.clamp(share + 0.4f * (unit(id, 2) - 0.5f), 0f, 1f) * (config.drop().max() - config.drop().min()));
        int drop = Math.min(wanted, top - lowest);
        if (drop < config.drop().min()) {
            return null;
        }
        float length = Math.max(config.length().min() + share * (config.length().max() - config.length().min()), COVERED + hallSpan + 2f * MIN_RUN);
        List<Step> steps = new ArrayList<>();
        int dropped = 0;
        for (float at = river; at < COVERED && dropped < Math.min(RAPIDS, drop); at += RAPID) {
            int height = leavingRoom(drop - dropped, LEAST_STEP);
            steps.add(new Step(at, height));
            dropped += height;
        }
        List<Integer> falls = falls(id, config.fallHeight(), drop - dropped);
        float needed = COVERED + falls.size() * ROOMY_RUN + hallSpan;
        length = Math.min(Math.max(length, needed), config.length().max());
        int room = (int) ((length - hallSpan - COVERED) / MIN_RUN);
        while (falls.size() > Math.max(0, room)) {
            falls.removeLast();
        }
        float hall = length - hallSpan;
        float spare = Math.max(0f, hall - COVERED - falls.size() * MIN_RUN);
        float weights = 0f;
        for (int fall = 0; fall < falls.size(); fall++) {
            weights += run(id, fall);
        }
        float at = COVERED;
        for (int fall = 0; fall < falls.size(); fall++) {
            at += MIN_RUN + spare * run(id, fall) / weights;
            steps.add(new Step(at, falls.get(fall)));
            dropped += falls.get(fall);
        }
        return dropped < config.drop().min() ? null : new Descent(top, List.copyOf(steps), length, hall);
    }

    /** The share of the spare length a run gets. Few get much of it, so short steps and long quiet stretches mix. */
    private static float run(long id, int fall) {
        float share = unit(id, 100 + fall);
        return 0.1f + share * share * share;
    }

    private static List<Integer> falls(long id, HydrologySettings.IntRange height, int drop) {
        List<Integer> falls = new ArrayList<>();
        int left = drop;
        while (left > 0) {
            float share = unit(id, 10 + falls.size());
            int fall = Math.min(left, height.min() + Math.round(share * share * (height.max() - height.min())));
            if (left - fall < height.min()) {
                fall = Math.min(left, height.max());
            }
            fall = leavingRoom(left, fall);
            falls.add(fall);
            left -= fall;
        }
        return falls;
    }

    /** The height of a step, changed where it would leave too little for another one. */
    private static int leavingRoom(int left, int height) {
        if (left - height == 0 || left - height >= LEAST_STEP) {
            return height;
        }
        return height > LEAST_STEP ? height - 1 : height + 1;
    }

    private static float unit(long id, int index) {
        return (float) CellHash.unit(CellHash.mix(id, SALT, index, 0));
    }

    int levelAt(float along) {
        int level = top;
        for (Step step : steps) {
            if (step.at() <= along) {
                level -= step.height();
            }
        }
        return level;
    }

    int bottom() {
        return levelAt(Float.MAX_VALUE);
    }

    int drop() {
        return top - bottom();
    }

    float hallHalfWidth() {
        return (length - hall) / HALL_SPAN;
    }

    /** The same descent with its hall drawn in, for a passage that found less room. */
    Descent within(float walked) {
        if (walked >= length) {
            return this;
        }
        float span = length - hall;
        List<Step> kept = new ArrayList<>();
        for (Step step : steps) {
            if (step.at() <= walked - span - MIN_RUN * 0.5f) {
                kept.add(step);
            }
        }
        return new Descent(top, List.copyOf(kept), walked, walked - span);
    }
}
