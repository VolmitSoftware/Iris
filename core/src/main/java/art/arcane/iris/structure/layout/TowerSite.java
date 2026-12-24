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
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildBox;
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.generation.procedural.built.BuildSite;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;
import art.arcane.iris.structure.layout.Masonry.Stone;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** The top of a tower as a place for a roof. Positions are those of the world; what stands around the tower stays. */
final class TowerSite implements BuildSite {
    private final WallDrawing wall;
    private final WallTower tower;
    private final BuildBox parent;
    private final Way way;
    private final Predicate<ProceduralCondition> conditions;
    private final Set<Long> own = new HashSet<>();

    /** Tells where somebody walks by, so that no eaves hang there. */
    interface Way {
        boolean leadsThrough(int x, int y, int z);
    }

    /** @param top the height of the tower's highest blocks */
    TowerSite(WallDrawing wall, WallTower tower, int top, Way way, Predicate<ProceduralCondition> conditions) {
        this.wall = wall;
        this.tower = tower;
        this.way = way;
        this.conditions = conditions;
        LayoutBounds plot = tower.plot();
        parent = new BuildBox(plot.minX(), top, plot.minZ(), plot.maxX(), top, plot.maxZ());
    }

    /** Drops what was left loose where the roof had to leave something out. */
    void settle() {
        Deque<Long> held = new ArrayDeque<>();
        Set<Long> loose = new HashSet<>();
        for (long key : own) {
            if (isOnTower(Masonry.x(key), Masonry.y(key), Masonry.z(key))) {
                held.add(key);
            } else {
                loose.add(key);
            }
        }
        while (!held.isEmpty()) {
            long key = held.remove();
            for (BlockFace face : BlockFace.values()) {
                long beside = Masonry.key(Masonry.x(key) + face.stepX(), Masonry.y(key) + face.stepY(), Masonry.z(key) + face.stepZ());
                if (loose.remove(beside)) {
                    held.add(beside);
                }
            }
        }
        for (long key : loose) {
            clear(Masonry.x(key), Masonry.y(key), Masonry.z(key));
        }
    }

    /** Whether it is over the tower or beside one of its blocks. */
    private boolean isOnTower(int x, int y, int z) {
        boolean isOn = tower.contains(x, z);
        for (int turn = 0; turn < 4 && !isOn; turn++) {
            BlockFace side = tower.inward().turned(turn);
            isOn = tower.contains(x + side.stepX(), z + side.stepZ()) && has(x + side.stepX(), y, z + side.stepZ());
        }
        return isOn;
    }

    @Override
    public boolean has(int x, int y, int z) {
        return wall.masonry.has(x, y, z);
    }

    @Override
    public boolean isUncut(int x, int y, int z) {
        Stone stone = wall.masonry.at(x, y, z);
        return stone != null && stone.shape().form() == BlockForm.FULL;
    }

    @Override
    public boolean put(int x, int y, int z, BuildBlock block) {
        long key = Masonry.key(x, y, z);
        boolean isFree = own.contains(key) || tower.contains(x, z) || !way.leadsThrough(x, y, z) && !has(x, y, z);
        if (isFree) {
            own.add(key);
            wall.masonry.put(x, y, z, wall.materials.roofs().get(BuildRole.of(block.role())).cut(block.shape()));
        }
        return isFree;
    }

    @Override
    public void remove(int x, int y, int z) {
        clear(x, y, z);
    }

    @Override
    public void clear(int x, int y, int z) {
        if (own.remove(Masonry.key(x, y, z))) {
            wall.masonry.open(x, z, y, y);
        }
    }

    @Override
    public void spare(int x, int y, int z) {
    }

    @Override
    public void corners(List<int[]> tops) {
    }

    @Override
    public void anchor(String name, int x, int y, int z, BlockFace facing) {
    }

    @Override
    public boolean holds(ProceduralCondition condition) {
        return conditions.test(condition);
    }

    @Override
    public BuildBox parent() {
        return parent;
    }
}
