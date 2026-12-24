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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;

import java.util.List;

/** Draws on another site with left and right swapped, so that east is west. */
record MirroredSite(BuildSite site) implements BuildSite {
    @Override
    public boolean has(int x, int y, int z) {
        return site.has(-x, y, z);
    }

    @Override
    public boolean isUncut(int x, int y, int z) {
        return site.isUncut(-x, y, z);
    }

    @Override
    public boolean put(int x, int y, int z, BuildBlock block) {
        return site.put(-x, y, z, block.mirrored());
    }

    @Override
    public void remove(int x, int y, int z) {
        site.remove(-x, y, z);
    }

    @Override
    public void clear(int x, int y, int z) {
        site.clear(-x, y, z);
    }

    @Override
    public void spare(int x, int y, int z) {
        site.spare(-x, y, z);
    }

    @Override
    public void indoors(int x, int y, int z) {
        site.indoors(-x, y, z);
    }

    @Override
    public void corners(List<int[]> tops) {
        site.corners(tops.stream().map(top -> new int[]{-top[0], top[1], top[2]}).toList());
    }

    @Override
    public void anchor(String name, int x, int y, int z, BlockFace facing) {
        site.anchor(name, -x, y, z, facing.mirrored());
    }

    @Override
    public boolean holds(ProceduralCondition condition) {
        return site.holds(condition);
    }

    @Override
    public BuildBox parent() {
        BuildBox outer = site.parent();
        return outer == null ? null : outer.mirrored();
    }

    @Override
    public BuildBox standing(int width, int height, int depth) {
        return site.standing(width, height, depth).mirrored();
    }
}
