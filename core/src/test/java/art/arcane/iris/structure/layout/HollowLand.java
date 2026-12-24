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

import java.util.ArrayList;
import java.util.List;

/** Land with a cave under some of its columns, open from {@code roof} blocks under the ground. */
record HollowLand(LayoutTerrain land, LayoutBounds cave, int roof, int height) implements LayoutTerrain {
    /** Land with a wide shaft in it, which lies on another side for every seed. */
    static HollowLand withMouth(LayoutTerrain land, int away, long seed) {
        int x = (int) Math.round(away * Math.sin(seed));
        int z = (int) Math.round(away * Math.cos(seed));
        return new HollowLand(land, new LayoutBounds(x, z, x, z).grown(5), 0, 34);
    }

    @Override
    public int ground(int x, int z) {
        return land.ground(x, z);
    }

    @Override
    public int waterSurface(int x, int z) {
        return land.waterSurface(x, z);
    }

    @Override
    public int minY() {
        return land.minY();
    }

    @Override
    public int maxY() {
        return land.maxY();
    }

    @Override
    public int hole(int x, int y, int z) {
        int over = Math.min(y, ground(x, z)) - ground(x, z) + roof;
        return cave.contains(x, z) && over < ROOF ? height + Math.min(0, over) : 0;
    }

    @Override
    public boolean isMouth(int x, int z) {
        return roof == 0 && cave.contains(x, z);
    }

    /** The columns where the cave is still open within five blocks of paving or an object. */
    List<String> openBeside(LayoutPlan plan) {
        List<String> open = new ArrayList<>();
        for (int x = cave.minX(); x <= cave.maxX(); x++) {
            for (int z = cave.minZ(); z <= cave.maxZ(); z++) {
                if (isMouth(x, z) && plan.ground().at(x, z) == null && isBuiltOn(plan, new LayoutBounds(x, z, x, z).grown(5))) {
                    open.add(x + "," + z);
                }
            }
        }
        return open;
    }

    private static boolean isBuiltOn(LayoutPlan plan, LayoutBounds around) {
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                GroundColumn column = plan.ground().at(x, z);
                if (column != null && column.surface().top() != null) {
                    return true;
                }
            }
        }
        return plan.pieces().stream().anyMatch(piece -> piece.plot().intersects(around, 0));
    }
}
