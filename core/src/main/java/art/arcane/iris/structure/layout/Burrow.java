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

import art.arcane.iris.structure.layout.DungeonLink.Step;

/** Digs the round, uneven way of a BURROW. */
final class Burrow {
    private static final int ROUGHNESS = 3;
    private static final double UNEVEN = 0.8D;
    /** The round is widest this far up, so its floor is broader than its top. */
    private static final double BELLY = 0.4D;
    private static final double BUMPS = 0.58D;
    private static final long SHAPE_SALT = 61L;
    private static final long BUMP_SALT = 63L;

    private final DungeonMason mason;

    Burrow(DungeonMason mason) {
        this.mason = mason;
    }

    void hollow(DungeonLink link, int index) {
        Step step = link.steps().get(index);
        boolean bulges = !step.stair() && index > 0 && index < link.steps().size() - 1;
        LayoutBounds columns = bulges ? link.columns(index).grown(1) : link.columns(index);
        double belly = 1 + (link.height() - 1) * BELLY;
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                double off = link.off(index, x, z);
                double aside = Math.pow(off / (link.spread().width() / 2D + 0.5D), 2);
                for (int up = 1; up <= link.height(); up++) {
                    int y = step.floor() + up;
                    double round = aside + Math.pow((up - belly) / (link.height() - belly + 0.45D), 2);
                    if (off < 1 || round < 1 + UNEVEN * (mason.patches(x, y, z, ROUGHNESS, SHAPE_SALT) - 0.5D)) {
                        mason.open(x, y, z, true);
                    }
                }
            }
        }
    }

    /** Takes out stones that would hang in the middle of it. */
    void tidy(DungeonLink link) {
        for (int index = 0; index < link.steps().size(); index++) {
            LayoutBounds columns = link.columns(index).grown(1);
            int floor = link.steps().get(index).floor();
            for (int x = columns.minX(); x <= columns.maxX(); x++) {
                for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                    for (int y = floor + link.height(); y > floor; y--) {
                        if (mason.isLoose(x, y, z)) {
                            mason.open(x, y, z, true);
                        }
                    }
                }
            }
        }
    }

    /** Whether loose ground lies against the wall there. */
    boolean isBump(DungeonLink link, int index, int x, int z) {
        double off = link.off(index, x, z);
        return !link.isCorner(index) && off >= 1 && off >= link.spread().width() / 2D - 1 && mason.patches(x, 0, z, ROUGHNESS, BUMP_SALT) > BUMPS;
    }
}
