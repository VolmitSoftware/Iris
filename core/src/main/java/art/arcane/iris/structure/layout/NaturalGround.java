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

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.function.IntPredicate;

/**
 * The land before rivers cut into it, without its caves. It is known at once, while planning the rivers around one site takes
 * seconds. Each column is sampled once, so use one per plan; not safe to share between threads.
 */
public final class NaturalGround implements LayoutTerrain {
    private static final int UNKNOWN = Integer.MIN_VALUE;

    private final IrisComplex complex;
    private final SuitedLand suited;
    private final IntPredicate heights;
    private final int minHeight;
    private final int height;
    private final int sea;
    private final Long2IntOpenHashMap grounds = new Long2IntOpenHashMap();

    /**
     * @param structure the key of the structure that is planned
     * @param heights   which heights the ground it stands on may have
     */
    public NaturalGround(Engine engine, String structure, IntPredicate heights) {
        this.complex = engine.getComplex();
        this.suited = new SuitedLand((x, z) -> StructurePlacementScope.suitsWithoutRivers(engine, structure, x, z),
                (x, z) -> StructurePlacementScope.reachesPastShore(engine, structure, x, z));
        this.heights = heights;
        this.minHeight = engine.getMinHeight();
        this.height = engine.getHeight();
        this.sea = minHeight + engine.getDimension().getFluidHeight();
        this.grounds.defaultReturnValue(UNKNOWN);
    }

    @Override
    public int ground(int x, int z) {
        long key = GroundWorks.key(x, z);
        int ground = grounds.get(key);
        if (ground == UNKNOWN) {
            ground = minHeight + complex.naturalTrueHeight(x, z);
            grounds.put(key, ground);
        }
        return ground;
    }

    @Override
    public int waterSurface(int x, int z) {
        int ground = ground(x, z);
        LandRuntime land = complex.getLand();
        // Dry ground of a datapack can lie below the sea.
        int water = land == null || land.plan().owner(x, z) == LandPlan.IRIS ? sea
                : minHeight + (int) Math.round(complex.getWaterHeadStream().getDouble(x, z));
        return ground < water ? water : DRY;
    }

    @Override
    public int minY() {
        return minHeight + 1;
    }

    @Override
    public int maxY() {
        return minHeight + height - 1;
    }

    @Override
    public boolean suits(int x, int z) {
        return suited.at(x, z);
    }

    @Override
    public boolean allows(int ground) {
        return heights.test(ground);
    }

    @Override
    public boolean suitsEdge(int x, int z) {
        return suited.atEdge(x, z);
    }
}
