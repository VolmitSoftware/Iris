package art.arcane.iris.testsupport;

import art.arcane.iris.structure.object.IrisObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/** Finds the blocks of a worn object that hang in the air, and what grew over it below the ground. */
public final class UnsupportedBlocks {
    private static final Pattern PARTIAL = Pattern.compile("^[a-z_:]*(_slab|_stairs|_wall|_fence|_fence_gate|_pane|_bars|_carpet|_door|_trapdoor|_bed|lantern|torch|vine|cobweb|chest)(\\[.*)?$");

    private static final Pattern OVERGROWTH = Pattern.compile("^[a-z_:]*(vine|_carpet|cobweb|hanging_roots|hanging_moss)(\\[.*)?$");

    private UnsupportedBlocks() {
    }

    /**
     * What is not joined to the ground through faces, and every carpet without a whole block under it.
     *
     * @param climbs whether the second state may rest on the edge of the first, as the steps of a roof do
     */
    public static List<String> of(IrisObject object, BiPredicate<String, String> climbs) {
        int groundY = object.getDetails().origin().getBlockY();
        Map<Long, String> states = new TreeMap<>();
        object.getBlocks().forEach((position, state) -> {
            if (!state.isAir()) {
                states.put(key(position.getBlockX(), position.getBlockY(), position.getBlockZ()), state.key());
            }
        });
        Set<Long> held = held(states, groundY, climbs);
        List<String> floating = new ArrayList<>();
        for (Map.Entry<Long, String> block : states.entrySet()) {
            long key = block.getKey();
            String state = block.getValue();
            String label = state + " " + x(key) + " " + (y(key) - groundY) + " " + z(key);
            String below = states.getOrDefault(key(x(key), y(key) - 1, z(key)), "air");
            if (!held.contains(key)) {
                floating.add(label + " touches nothing that stands");
            } else if (state.contains("carpet") && y(key) > groundY && !hasWholeTop(below)) {
                floating.add(label + " lies on " + below);
            }
        }
        return floating;
    }

    /** What grew below the row the object stands on, where it would take the place of the ground beside a wall. A crypt is dug and may be overgrown. */
    public static List<String> overgrowthInTheGround(IrisObject object) {
        int groundY = object.getDetails().origin().getBlockY();
        Map<Long, String> growth = new TreeMap<>();
        object.getBlocks().forEach((position, state) -> {
            if (position.getBlockY() < groundY && OVERGROWTH.matcher(state.key()).matches()) {
                growth.put(key(position.getBlockX(), position.getBlockY(), position.getBlockZ()), state.key());
            }
        });
        ArrayDeque<Long> open = new ArrayDeque<>();
        object.getDetails().cleared().forEach(position -> open.add(key(position.getBlockX(), position.getBlockY(), position.getBlockZ())));
        while (!open.isEmpty()) {
            for (long beside : beside(open.remove())) {
                if (growth.remove(beside) != null) {
                    open.add(beside);
                }
            }
        }
        List<String> buried = new ArrayList<>();
        growth.forEach((key, state) -> buried.add(state + " " + x(key) + " " + (y(key) - groundY) + " " + z(key) + " lies in the ground"));
        return buried;
    }

    private static boolean hasWholeTop(String state) {
        return state.contains("half=top") || state.contains("type=top") || state.contains("type=double") || !state.equals("air") && !PARTIAL.matcher(state).matches();
    }

    private static Set<Long> held(Map<Long, String> states, int groundY, BiPredicate<String, String> climbs) {
        Set<Long> held = new HashSet<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        for (long key : states.keySet()) {
            if (y(key) <= groundY && held.add(key)) {
                open.add(key);
            }
        }
        while (!open.isEmpty()) {
            long key = open.poll();
            for (int step = 0; step < 27; step++) {
                int stepX = step % 3 - 1;
                int stepY = step / 3 % 3 - 1;
                int stepZ = step / 9 - 1;
                int apart = Math.abs(stepX) + Math.abs(stepY) + Math.abs(stepZ);
                long beside = key(x(key) + stepX, y(key) + stepY, z(key) + stepZ);
                String state = states.get(beside);
                if (state != null && (apart == 1 || apart == 2 && stepY == 1 && climbs.test(states.get(key), state)) && held.add(beside)) {
                    open.add(beside);
                }
            }
        }
        return held;
    }

    private static long[] beside(long key) {
        return new long[]{key + (1L << 40), key - (1L << 40), key + (1L << 20), key - (1L << 20), key + 1L, key - 1L};
    }

    private static long key(int x, int y, int z) {
        return (long) (x + 512) << 40 | (long) (y + 512) << 20 | (z + 512);
    }

    private static int x(long key) {
        return (int) (key >> 40) - 512;
    }

    private static int y(long key) {
        return (int) (key >> 20 & 0xFFFFF) - 512;
    }

    private static int z(long key) {
        return (int) (key & 0xFFFFF) - 512;
    }
}
