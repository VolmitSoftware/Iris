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
package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.PartNoise;

import java.util.ArrayList;
import java.util.List;

/** The outline, the ground and the ceiling of a CAVERN, all uneven, with level ground where people walk through. */
final class GrownCave {
    private static final int LOBES = 4;
    private static final int LARGE = 14;
    private static final double HEART = 0.74D;
    private static final double SMALL_HEART = 0.95D;
    private static final double LOBE_AWAY = 0.55D;
    private static final double LOBE = 0.36D;
    /** The bay behind a door, so that nobody comes in through a slit. */
    private static final double DOOR_LOBE = 0.34D;
    private static final double DOOR_AWAY = 0.7D;
    private static final double UNEVEN = 0.42D;
    private static final double RAGGED = 0.16D;
    private static final int WIDE_PATCH = 5;
    private static final int SMALL_PATCH = 2;
    private static final int HILLS = 7;
    /** How much of a slope is level, so that it does not climb in straight steps. */
    private static final double LEVEL_STRETCHES = 0.36D;
    private static final double HILLS_FROM = 0.52D;
    /** Half blocks a hill rises at most. */
    private static final int HIGHEST_HILL = 6;
    private static final int LEVELLING = 24;
    private static final int LOWEST = 3;
    private static final double BUMPS = 2.6D;
    private static final int STEEP = 7;
    private static final int LEVEL = 0;

    private GrownCave() {
    }

    /** @param doors the sides one comes in at */
    static RoomGrid outline(LayoutBounds inside, Iterable<BlockFace> doors, long seed) {
        List<double[]> lobes = new ArrayList<>();
        boolean large = Math.min(inside.width(), inside.depth()) >= LARGE;
        lobes.add(new double[]{0, 0, large ? HEART : SMALL_HEART});
        for (int lobe = 0; large && lobe < LOBES; lobe++) {
            double angle = 2 * Math.PI * (lobe + 0.8D * PartNoise.hash(lobe, 0, 0, seed)) / LOBES;
            lobes.add(new double[]{LOBE_AWAY * Math.cos(angle), LOBE_AWAY * Math.sin(angle), LOBE * (1 + 0.5D * PartNoise.hash(lobe, 1, 0, seed))});
        }
        doors.forEach(side -> lobes.add(new double[]{DOOR_AWAY * side.stepX(), DOOR_AWAY * side.stepZ(), DOOR_LOBE}));
        RoomGrid open = new RoomGrid(inside, 0);
        open.each((x, z) -> {
            double fromX = (2D * x - inside.minX() - inside.maxX()) / inside.width();
            double fromZ = (2D * z - inside.minZ() - inside.maxZ()) / inside.depth();
            double depth = Double.NEGATIVE_INFINITY;
            for (double[] lobe : lobes) {
                depth = Math.max(depth, lobe[2] - Math.hypot(fromX - lobe[0], fromZ - lobe[1]));
            }
            double uneven = UNEVEN * (PartNoise.patches(x, 0, z, WIDE_PATCH, seed) - 0.5D) + RAGGED * (PartNoise.patches(x, 1, z, SMALL_PATCH, seed) - 0.5D);
            open.set(x, z, depth + uneven > 0 ? 1 : 0);
        });
        return open;
    }

    /** Closes what the ways do not lead to, and opens single blocks of rock that stand alone. */
    static void tidy(RoomGrid open, List<int[]> ways) {
        LayoutBounds inside = open.inside();
        open.each((x, z) -> {
            int around = 0;
            for (int side = 0; side < 4; side++) {
                around += open.get(x + RoomGrid.AROUND[side][0], z + RoomGrid.AROUND[side][1], 0);
            }
            if (open.get(x, z) == 0 && around >= 3) {
                open.set(x, z, 1);
            }
        });
        RoomGrid reached = RoomGrid.reached(inside, ways, (x, z) -> open.get(x, z) == 1);
        open.each((x, z) -> open.set(x, z, reached.get(x, z)));
    }

    /**
     * The ground in half blocks over the floor, never rising more than one from column to column.
     *
     * @param level the columns that have to stay level
     */
    static RoomGrid ground(RoomGrid open, List<int[]> level, int height, long seed) {
        LayoutBounds inside = open.inside();
        RoomGrid depths = RoomGrid.depths(inside, (x, z) -> open.get(x, z) == 1);
        RoomGrid ground = new RoomGrid(inside, 0);
        int highest = Math.min(HIGHEST_HILL, height - LOWEST);
        ground.each((x, z) -> {
            double hill = Math.max(0, PartNoise.patches(x, 2, z, HILLS, seed) - HILLS_FROM) / (1 - HILLS_FROM) * highest;
            double shore = depths.get(x, z) == 1 && PartNoise.patches(x, 3, z, SMALL_PATCH + 1, seed) > 0.5D ? 1 : 0;
            ground.set(x, z, highest <= 0 ? 0 : (int) Math.round(hill + shore));
        });
        level.forEach(column -> ground.set(column[0], column[1], LEVEL));
        for (int round = 0; round < LEVELLING; round++) {
            ground.each((x, z) -> {
                int lowest = Integer.MAX_VALUE - 1;
                for (int side = 0; side < 4; side++) {
                    int nextX = x + RoomGrid.AROUND[side][0];
                    int nextZ = z + RoomGrid.AROUND[side][1];
                    lowest = open.get(nextX, nextZ, 0) == 1 ? Math.min(lowest, ground.get(nextX, nextZ)) : lowest;
                }
                int rise = PartNoise.patches(x, 5, z, SMALL_PATCH, seed) < LEVEL_STRETCHES ? 0 : 1;
                ground.set(x, z, Math.min(ground.get(x, z), lowest + rise));
            });
        }
        RoomGrid reached = RoomGrid.reached(inside, level, (x, z) -> open.get(x, z) == 1 && ground.get(x, z) == LEVEL);
        ground.each((x, z) -> ground.set(x, z, ground.get(x, z) == LEVEL && reached.get(x, z) == 0 ? 1 : ground.get(x, z)));
        return ground;
    }

    /**
     * How high it is over the floor, lowest at the walls.
     *
     * @param even whether the ceiling is as smooth as a vault
     */
    static RoomGrid tops(RoomGrid open, RoomGrid ground, int height, boolean even, long seed) {
        LayoutBounds inside = open.inside();
        RoomGrid depths = RoomGrid.depths(inside, (x, z) -> open.get(x, z) == 1);
        int[] deepest = new int[1];
        depths.each((x, z) -> deepest[0] = Math.max(deepest[0], depths.get(x, z)));
        int lowest = Math.min(LOWEST, height);
        RoomGrid tops = new RoomGrid(inside, height);
        tops.each((x, z) -> {
            double in = Math.min(1, (depths.get(x, z) - 0.5D) / Math.min(STEEP, Math.max(1, deepest[0])));
            double bumps = even ? 0 : BUMPS * Math.min(1, (height - lowest) / 4D) * (PartNoise.patches(x, 4, z, SMALL_PATCH + 1, seed) - 0.6D);
            int top = (int) Math.round(lowest + (height - lowest) * Math.sqrt(1 - (1 - in) * (1 - in)) + bumps);
            tops.set(x, z, Math.clamp(top, Math.min(height, Math.max(lowest, Math.ceilDiv(ground.get(x, z), 2) + lowest)), height));
        });
        return tops;
    }
}
