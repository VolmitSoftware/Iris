/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.probe;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Looks for what would not stay as it was built: blocks nothing holds, fluids that run out, and things that burn beside lava. */
final class SheetCheck {
    private static final Pattern BURNS = Pattern.compile(
            "bookshelf|chest|barrel|crafting_table|loom|carpet|wool|banner|composter|lectern|cartography|fletching|smithing|jukebox|note_block|oak_|spruce_|birch_|acacia_|jungle_|cherry_|bamboo|target|bee");
    private static final Pattern LOOSE = Pattern.compile("carpet|torch|lantern|roots|fungus|sprouts|nether_wart\\b|vines|lichen|button|pressure|door|flower_pot|potted|candle|_rail|ladder");
    private static final int[][] AROUND = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}};
    private static final String[] FACES = {"east", "west", "south", "north", "down", "up"};
    private static final int BURNS_WITHIN = 2;

    private final SheetLand land;
    private final Map<String, Integer> found = new TreeMap<>();
    private final Map<String, String> where = new HashMap<>();

    private SheetCheck(SheetLand land) {
        this.land = land;
    }

    static void print(SheetLand land, String label, Map<Long, NativeBlockState> built) {
        SheetCheck check = new SheetCheck(land);
        long solid = built.values().stream().filter(state -> !state.isAir()).count();
        built.forEach((at, state) -> check.look(state, SheetLand.x(at), SheetLand.y(at), SheetLand.z(at)));
        System.out.println("  CHECK " + label + " solid=" + solid + " air=" + (built.size() - solid));
        check.found.forEach((what, count) -> System.out.println("  CHECK   " + what + " x" + count + " at " + check.where.get(what)));
    }

    private void look(NativeBlockState state, int x, int y, int z) {
        String name = name(state);
        if (name.equals("lava") || name.equals("water")) {
            for (int side = 0; side < AROUND.length - 1; side++) {
                NativeBlockState beside = land.get(x + AROUND[side][0], y + AROUND[side][1], z + AROUND[side][2]);
                if (!name(beside).equals(name) && !beside.isSolid()) {
                    note(name + " runs out over " + name(beside), x, y, z);
                }
            }
            if (name.equals("lava")) {
                burning(x, y, z);
            }
        } else if (!state.isAir() && LOOSE.matcher(name).find() && !isHeld(x, y, z, state.key(), name)) {
            note("loose " + name, x, y, z);
        }
    }

    private void burning(int x, int y, int z) {
        for (int offX = -BURNS_WITHIN; offX <= BURNS_WITHIN; offX++) {
            for (int offZ = -BURNS_WITHIN; offZ <= BURNS_WITHIN; offZ++) {
                for (int up = -1; up <= BURNS_WITHIN + 1; up++) {
                    String near = name(land.get(x + offX, y + up, z + offZ));
                    if (BURNS.matcher(near).find()) {
                        note("burns near lava: " + near, x + offX, y + up, z + offZ);
                    }
                }
            }
        }
    }

    private void note(String what, int x, int y, int z) {
        found.merge(what, 1, Integer::sum);
        where.putIfAbsent(what, x + "," + y + "," + z);
    }

    private boolean isHeld(int x, int y, int z, String state, String name) {
        if (name.contains("lichen")) {
            for (int side = 0; side < FACES.length; side++) {
                if (state.contains(FACES[side] + "=true") && isSolid(x + AROUND[side][0], y + AROUND[side][1], z + AROUND[side][2])) {
                    return true;
                }
            }
            return false;
        }
        if (name.contains("weeping_vines") || name.equals("hanging_roots") || state.contains("hanging=true")) {
            return !land.get(x, y + 1, z).isAir();
        }
        if (name.contains("wall_torch") || name.equals("ladder")) {
            return state.contains("facing=north") ? isSolid(x, y, z + 1) : state.contains("facing=south") ? isSolid(x, y, z - 1)
                    : state.contains("facing=east") ? isSolid(x - 1, y, z) : isSolid(x + 1, y, z);
        }
        if (name.contains("trapdoor") || name.contains("button")) {
            return true;
        }
        String below = name(land.get(x, y - 1, z));
        if (!name.startsWith("potted") && (name.contains("roots") || name.contains("fungus") || name.contains("sprouts"))) {
            return below.contains("nylium") || below.contains("soul_so") || below.contains("grass_block") || below.contains("dirt") || below.contains("moss") || below.contains("mycelium");
        }
        if (name.equals("nether_wart")) {
            return below.equals("soul_sand");
        }
        return !land.get(x, y - 1, z).isAir() && !land.get(x, y - 1, z).isFluid();
    }

    private boolean isSolid(int x, int y, int z) {
        return land.get(x, y, z).isSolid();
    }

    private static String name(NativeBlockState state) {
        String text = state.key();
        int from = text.indexOf(':') + 1;
        int to = text.indexOf('[');
        return to < 0 ? text.substring(from) : text.substring(from, to);
    }
}
