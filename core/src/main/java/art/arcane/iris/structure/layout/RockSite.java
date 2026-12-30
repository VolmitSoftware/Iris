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
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.BuildBox;
import art.arcane.iris.generation.procedural.built.BuildSite;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;

import java.util.List;

/** Where a dungeon puts its blocks. The rock around what it hollowed out holds things like a wall it built. */
record RockSite(BuildSite site, Excavation rock) implements BuildSite {
    @Override
    public boolean has(int x, int y, int z) {
        return site.has(x, y, z) || isRock(x, y, z);
    }

    @Override
    public boolean isUncut(int x, int y, int z) {
        return site.has(x, y, z) ? site.isUncut(x, y, z) : isRock(x, y, z);
    }

    private boolean isRock(int x, int y, int z) {
        return !rock.isOpen(x, y, z) && !rock.isKept(x, y, z);
    }

    @Override
    public boolean put(int x, int y, int z, BuildBlock block) {
        return site.put(x, y, z, block);
    }

    @Override
    public void remove(int x, int y, int z) {
        site.remove(x, y, z);
    }

    @Override
    public void clear(int x, int y, int z) {
        site.clear(x, y, z);
    }

    @Override
    public void spare(int x, int y, int z) {
        site.spare(x, y, z);
    }

    @Override
    public void indoors(int x, int y, int z) {
        site.indoors(x, y, z);
    }

    @Override
    public void corners(List<int[]> tops) {
        site.corners(tops);
    }

    @Override
    public void anchor(String name, int x, int y, int z, BlockFace facing) {
        site.anchor(name, x, y, z, facing);
    }

    @Override
    public boolean holds(ProceduralCondition condition) {
        return site.holds(condition);
    }

    @Override
    public BuildBox parent() {
        return site.parent();
    }
}
