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

package art.arcane.iris.generation.procedural.part;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

/** Round pockets bored into a solid from its surface, packed so close that only thin walls stay between them. */
final class FieldPockets {
    private static final double WALL_BLOCKS = 1.1;
    private static final double SHALLOWEST = 0.8;
    private static final double DEEPEST = 1.7;
    private static final double SAMPLE_SPACING_BLOCKS = 0.5;
    /** Open pockets gather in patches this many pockets across. */
    private static final double PATCH_POCKETS = 3;

    private FieldPockets() {
    }

    /**
     * @param size    how wide a pocket is, in blocks
     * @param share   how much of the surface has pockets, from 0 to 1
     * @param shell   how thick the wall of a hollow solid is; every pocket goes through it
     * @param samples told how many blocks each step looks at, and may refuse
     */
    static void carve(FieldGrid grid, double size, double share, double shell, long seed, LongConsumer samples) {
        List<double[]> bored = new ArrayList<>();
        for (Mouth mouth : mouths(grid, size + WALL_BLOCKS, seed)) {
            if (share < 1 && FieldNoise.smooth(mouth.x(), mouth.y(), mouth.z(), size * PATCH_POCKETS, seed + 1) > share) {
                continue;
            }
            double[] out = grid.outward(mouth.x(), mouth.y(), mouth.z());
            if (out != null) {
                double depth = size * (SHALLOWEST + (DEEPEST - SHALLOWEST) * PartNoise.hash(mouth.x(), mouth.y(), mouth.z(), seed + 2));
                bore(new double[]{mouth.x(), mouth.y(), mouth.z()}, out, Math.max(depth, shell > 0 ? shell + size : 0), size * 0.5, bored);
            }
        }
        for (double[] ball : bored) {
            samples.accept(grid.carveWithin(ball, ball[3], (x, y, z) -> y > 0
                    && Math.hypot(Math.hypot(x - ball[0], y - ball[1]), z - ball[2]) <= ball[3]));
        }
    }

    private static void bore(double[] from, double[] out, double depth, double radius, List<double[]> bored) {
        for (double in = -1; in <= depth; in += SAMPLE_SPACING_BLOCKS) {
            double[] center = Vectors.addScaled(from, out, -in);
            // The end of a pocket is round.
            double left = Math.max(0, depth - in);
            double width = left >= radius ? radius : Math.sqrt(Math.max(0, radius * radius - (radius - left) * (radius - left)));
            bored.add(new double[]{center[0], center[1], center[2], width});
        }
    }

    /** Surface blocks picked in random order, none nearer to another than {@code spacing}. */
    private static List<Mouth> mouths(FieldGrid grid, double spacing, long seed) {
        List<Mouth> surface = new ArrayList<>();
        grid.forEachSolid((x, y, z) -> {
            if (y > 0 && grid.isOpenSided(x, y, z)) {
                surface.add(new Mouth(x, y, z, PartNoise.hash(x, y, z, seed)));
            }
        });
        surface.sort(Comparator.comparingDouble(Mouth::order).thenComparingInt(Mouth::y).thenComparingInt(Mouth::x).thenComparingInt(Mouth::z));
        List<Mouth> chosen = new ArrayList<>();
        // Cells as wide as the spacing, so whatever is too near a mouth lies in its own cell or one beside it.
        int cell = (int) Math.ceil(spacing);
        Map<Long, List<Mouth>> taken = new HashMap<>();
        for (Mouth candidate : surface) {
            if (!isTaken(candidate, spacing, cell, taken)) {
                chosen.add(candidate);
                taken.computeIfAbsent(cellOf(candidate, cell, 0, 0, 0), ignored -> new ArrayList<>()).add(candidate);
            }
        }
        return chosen;
    }

    private static boolean isTaken(Mouth candidate, double spacing, int cell, Map<Long, List<Mouth>> taken) {
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    for (Mouth near : taken.getOrDefault(cellOf(candidate, cell, x, y, z), List.of())) {
                        if (near.isWithin(spacing, candidate)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static long cellOf(Mouth mouth, int cell, int x, int y, int z) {
        return PartCanvas.key(Math.floorDiv(mouth.x(), cell) + x, Math.floorDiv(mouth.y(), cell) + y, Math.floorDiv(mouth.z(), cell) + z);
    }

    private record Mouth(int x, int y, int z, double order) {
        boolean isWithin(double distance, Mouth other) {
            return Math.hypot(Math.hypot(x - other.x, y - other.y), z - other.z) < distance;
        }
    }
}
